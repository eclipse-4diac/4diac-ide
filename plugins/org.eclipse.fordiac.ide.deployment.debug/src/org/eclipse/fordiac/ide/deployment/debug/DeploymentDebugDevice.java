/*******************************************************************************
 * Copyright (c) 2024 Martin Erich Jobst, Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Jobst - initial API and implementation and/or initial documentation
 *   Michael Oberlehner - watch sub-elements of internal FBs
 *******************************************************************************/
package org.eclipse.fordiac.ide.deployment.debug;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.core.resources.IMarkerDelta;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Status;
import org.eclipse.debug.core.DebugEvent;
import org.eclipse.debug.core.DebugException;
import org.eclipse.debug.core.DebugPlugin;
import org.eclipse.debug.core.ILaunch;
import org.eclipse.debug.core.model.IBreakpoint;
import org.eclipse.debug.core.model.IMemoryBlock;
import org.eclipse.debug.core.model.IProcess;
import org.eclipse.debug.core.model.IThread;
import org.eclipse.fordiac.ide.debug.EvaluatorDebugVariable;
import org.eclipse.fordiac.ide.deployment.debug.DeploymentLaunchConfigurationAttributes.DeploymentLaunchWatchpoint;
import org.eclipse.fordiac.ide.deployment.debug.breakpoint.DeploymentWatchpoint;
import org.eclipse.fordiac.ide.deployment.debug.watch.DeploymentDebugWatchData;
import org.eclipse.fordiac.ide.deployment.debug.watch.IContainerWatch;
import org.eclipse.fordiac.ide.deployment.debug.watch.ISubContainerWatch;
import org.eclipse.fordiac.ide.deployment.debug.watch.IVarDeclarationWatch;
import org.eclipse.fordiac.ide.deployment.debug.watch.IWatch;
import org.eclipse.fordiac.ide.deployment.debug.watch.IWatch.Source;
import org.eclipse.fordiac.ide.deployment.devResponse.Response;
import org.eclipse.fordiac.ide.deployment.exceptions.DeploymentException;
import org.eclipse.fordiac.ide.deployment.interactors.DeviceManagementInteractorFactory;
import org.eclipse.fordiac.ide.deployment.interactors.IDeviceManagementExecutorService;
import org.eclipse.fordiac.ide.deployment.interactors.SharedWatchDeviceManagementInteractor;
import org.eclipse.fordiac.ide.deployment.util.DeploymentHelper;
import org.eclipse.fordiac.ide.model.eval.EvaluatorCache;
import org.eclipse.fordiac.ide.model.eval.EvaluatorException;
import org.eclipse.fordiac.ide.model.eval.variable.Variable;
import org.eclipse.fordiac.ide.model.libraryElement.AutomationSystem;
import org.eclipse.fordiac.ide.model.libraryElement.Device;
import org.eclipse.fordiac.ide.model.libraryElement.INamedElement;
import org.eclipse.fordiac.ide.model.libraryElement.Resource;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;

public class DeploymentDebugDevice extends DeploymentDebugElement implements IDeploymentDebugTarget {

	private final Device device;
	private final String profile;
	private volatile String mgrID;
	private final boolean allowTerminate;
	private final Duration pollingInterval;
	private final List<DeploymentLaunchWatchpoint> launchWatches;
	private final IDeviceManagementExecutorService deviceManagementExecutor;
	private final Map<String, DeploymentDebugResource> resources = new ConcurrentSkipListMap<>();
	private final Map<String, IWatch> watches = new ConcurrentSkipListMap<>();
	private final AtomicLong variableUpdateCount = new AtomicLong();

	private boolean terminate;

	public DeploymentDebugDevice(final Device device, final DeploymentDebugTarget debugTarget,
			final boolean allowTerminate, final Duration pollingInterval,
			final List<DeploymentLaunchWatchpoint> launchWatches, final String profile) {
		super(debugTarget);
		this.device = Objects.requireNonNull(device);
		this.profile = profile != null ? profile : device.getProfile();
		this.mgrID = DeploymentHelper.getMgrIDSafe(device);
		this.allowTerminate = allowTerminate;
		this.pollingInterval = pollingInterval;
		this.launchWatches = launchWatches;

		deviceManagementExecutor = IDeviceManagementExecutorService.of(new SharedWatchDeviceManagementInteractor(
				DeviceManagementInteractorFactory.INSTANCE.getDeviceManagementInteractor(device, null, profile)));

		DebugPlugin.getDefault().getBreakpointManager().addBreakpointListener(this);
		debugTarget.getLaunch().addDebugTarget(this);

		fireCreationEvent();
	}

	protected void terminated() {
		DebugPlugin.getDefault().getBreakpointManager().removeBreakpointListener(this);
		incrementVariableUpdateCount();
		watches.values().forEach(IWatch::disconnected);
		getPrimaryDebugTarget().updateWatches(false);
		fireTerminateEvent();
	}

	protected void updateResources(final List<org.eclipse.fordiac.ide.deployment.devResponse.Resource> response) {
		final Set<String> resourceNames = response.stream()
				.map(org.eclipse.fordiac.ide.deployment.devResponse.Resource::getName).collect(Collectors.toSet());
		if (resources.keySet().retainAll(resourceNames)) {
			fireChangeEvent(DebugEvent.CONTENT);
		}
		response.forEach(this::updateResource);
	}

	private void updateResource(final org.eclipse.fordiac.ide.deployment.devResponse.Resource devResource) {
		final DeploymentDebugResource resource = resources.computeIfAbsent(devResource.getName(), this::createResource);
		if (resource != null) {
			resource.setStatus(devResource.getStatus());
		}
	}

	private DeploymentDebugResource createResource(final String name) {
		final Resource resource = device.getResourceNamed(name);
		if (resource == null) {
			return null;
		}
		// added resources will fire their own CREATE events
		return new DeploymentDebugResource(resource, this);
	}

	protected void updateWatches(final Response response) {
		incrementVariableUpdateCount();
		final DeploymentDebugWatchData watchData = new DeploymentDebugWatchData(response);
		try (EvaluatorCache _ = EvaluatorCache.open()) {
			watches.values().forEach(watch -> watch.updateValue(watchData));
		}
		getPrimaryDebugTarget().updateWatches(false);
	}

	protected void handleDeviceError(final DeploymentException exception) {
		ILog.get().warn(exception.getLocalizedMessage(), exception);
		if (canDisconnect()) {
			deviceManagementExecutor.shutdown();
			terminated();
		}
	}

	public void connect() throws DebugException {
		try {
			mgrID = DeploymentHelper.getMgrIDSafe(device);
			deviceManagementExecutor.connect();
			deviceManagementExecutor.queryResourcesPeriodically(this::updateResources, this::handleDeviceError,
					pollingInterval.toMillis(), TimeUnit.MILLISECONDS);
			deviceManagementExecutor.readWatchesPeriodically(this::updateWatches, this::handleDeviceError,
					pollingInterval.toMillis(), TimeUnit.MILLISECONDS);
			try (EvaluatorCache _ = EvaluatorCache.open()) {
				launchWatches.forEach(this::addWatch);
				Stream.of(DebugPlugin.getDefault().getBreakpointManager().getBreakpoints())
						.forEachOrdered(this::breakpointAdded);
			}
		} catch (final DeploymentException e) {
			throw new DebugException(Status
					.error(MessageFormat.format(Messages.DeploymentDebugDevice_ConnectError, device.getName()), e));
		} finally {
			fireChangeEvent(DebugEvent.STATE);
		}
	}

	@Override
	public void disconnect() throws DebugException {
		try {
			deviceManagementExecutor.close();
		} catch (final Exception e) {
			throw new DebugException(Status
					.error(MessageFormat.format(Messages.DeploymentDebugDevice_DisconnectError, device.getName()), e));
		} finally {
			terminated();
		}
	}

	@Override
	public void terminate() throws DebugException {
		deviceManagementExecutor.killDeviceAsync(device);
		terminate = true;
		disconnect();
	}

	@Override
	public long getVariableUpdateCount() {
		return variableUpdateCount.get();
	}

	public long incrementVariableUpdateCount() {
		return variableUpdateCount.incrementAndGet();
	}

	@Override
	public TypeLibrary getTypeLibrary() {
		return device.getAutomationSystem().getTypeLibrary();
	}

	@Override
	public EvaluatorDebugVariable createVariable(final Variable<?> variable, final String expression) {
		return new DeploymentDebugVariable(variable, expression, this);
	}

	@Override
	public Map<String, IWatch> getWatches() {
		return Collections.unmodifiableMap(watches);
	}

	@Override
	public boolean canResume() {
		return resources.values().stream().anyMatch(DeploymentDebugResource::canResume);
	}

	@Override
	public boolean canSuspend() {
		return resources.values().stream().anyMatch(DeploymentDebugResource::canSuspend);
	}

	@Override
	public boolean isSuspended() {
		return !resources.isEmpty() && resources.values().stream().allMatch(DeploymentDebugResource::isSuspended);
	}

	@Override
	public void resume() throws DebugException {
		for (final DeploymentDebugResource resource : resources.values()) {
			if (resource.canResume()) {
				resource.resume();
			}
		}
	}

	@Override
	public void suspend() throws DebugException {
		for (final DeploymentDebugResource resource : resources.values()) {
			if (resource.canSuspend()) {
				resource.suspend();
			}
		}
	}

	@Override
	public boolean supportsBreakpoint(final IBreakpoint breakpoint) {
		return breakpoint instanceof final DeploymentWatchpoint watchpoint && watchpoint.isRelevant(getSystem());
	}

	@Override
	public void breakpointAdded(final IBreakpoint breakpoint) {
		if (breakpoint instanceof final DeploymentWatchpoint watchpoint && watchpoint.isEnabled()
				&& watchpoint.isRelevant(getSystem())) {
			addWatch(watchpoint);
		}
	}

	@Override
	public void breakpointRemoved(final IBreakpoint breakpoint, final IMarkerDelta delta) {
		if (breakpoint instanceof final DeploymentWatchpoint watchpoint && watchpoint.isRelevant(getSystem())) {
			removeWatch(watchpoint);
		}
	}

	@Override
	public void breakpointChanged(final IBreakpoint breakpoint, final IMarkerDelta delta) {
		if (breakpoint instanceof final DeploymentWatchpoint watchpoint && watchpoint.isRelevant(getSystem())) {
			if (watchpoint.isEnabledChanged(delta)) {
				if (watchpoint.isEnabled()) {
					addWatch(watchpoint);
				} else {
					removeWatch(watchpoint);
				}
			} else {
				if (watchpoint.isForceChanged(delta)) {
					updateForce(watchpoint);
				}
				if (watchpoint.isPinnedChanged(delta)) {
					updatePinned(watchpoint);
				}
				if (watchpoint.isWatchSubElementsChanged(delta)) {
					updateWatchSubElements(watchpoint);
				}
			}
		}
	}

	protected void addWatch(final DeploymentLaunchWatchpoint watchpoint) {
		final Optional<INamedElement> element = watchpoint.getTarget(device);
		if (element.isPresent()) {
			try {
				final IWatch watch = watches.computeIfAbsent(element.get().getQualifiedName(),
						name -> IWatch.watchFor(name, element.get(), this));
				watch.setSource(Source.LAUNCH);
				if (watch instanceof final ISubContainerWatch subContainerWatch) {
					subContainerWatch.setWatchSubElements(watchpoint.watchSubElements());
				}
				getPrimaryDebugTarget().updateWatches(true);
				watch.addWatch();
				if (watchpoint.isForceEnabled() && watch instanceof final IVarDeclarationWatch variableWatch) {
					variableWatch.forceValue(watchpoint.forceValue());
				}
			} catch (CoreException | EvaluatorException e) {
				ILog.get().warn("Cannot create watch for watchpoint: " + watchpoint, e); //$NON-NLS-1$
			}
		}
	}

	protected void addWatch(final DeploymentWatchpoint watchpoint) {
		final Optional<INamedElement> element = watchpoint.getTarget(device);
		if (element.isPresent()) {
			try {
				final IWatch watch = watches.computeIfAbsent(element.get().getQualifiedName(),
						name -> IWatch.watchFor(name, element.get(), this));
				watch.setSource(Source.BREAKPOINT);
				watch.setPinned(watchpoint.isPinned());
				if (watch instanceof final ISubContainerWatch subContainerWatch) {
					subContainerWatch.setWatchSubElements(watchpoint.isWatchSubElements());
				}
				getPrimaryDebugTarget().updateWatches(true);
				watch.addWatch();
				if (watchpoint.isForceEnabled() && watch instanceof final IVarDeclarationWatch variableWatch) {
					variableWatch.forceValue(watchpoint.getForceValue());
				}
				watchpoint.setInstalled(true);
			} catch (CoreException | EvaluatorException e) {
				ILog.get().warn("Cannot create watch for watchpoint: " + watchpoint, e); //$NON-NLS-1$
			}
		}
	}

	protected void removeWatch(final DeploymentWatchpoint watchpoint) {
		final IWatch watch = watches.remove(watchpoint.getLocation());
		if (watch != null) {
			try {
				getPrimaryDebugTarget().updateWatches(true);
				if (watch instanceof final IVarDeclarationWatch variableWatch && variableWatch.isForced()) {
					variableWatch.clearForce();
				}
				watch.removeWatch();
			} catch (final DebugException e) {
				ILog.get().warn("Cannot remove watch for watchpoint: " + watchpoint, e); //$NON-NLS-1$
			}
		}
	}

	protected void updateForce(final DeploymentWatchpoint watchpoint) {
		final IWatch watch = watches.get(watchpoint.getLocation());
		if (watch instanceof final IVarDeclarationWatch variableWatch) {
			try {
				getPrimaryDebugTarget().updateWatches(false);
				if (watchpoint.isForceEnabled()) {
					variableWatch.forceValue(watchpoint.getForceValue());
				} else {
					variableWatch.clearForce();
				}
			} catch (final DebugException e) {
				ILog.get().warn("Cannot update watch for watchpoint: " + watchpoint, e); //$NON-NLS-1$
			}
		}
	}

	protected void updatePinned(final DeploymentWatchpoint watchpoint) {
		final IWatch watch = watches.get(watchpoint.getLocation());
		if (watch != null) {
			watch.setPinned(watchpoint.isPinned());
			getPrimaryDebugTarget().updateWatches(true);
		}
	}

	protected void updateWatchSubElements(final DeploymentWatchpoint watchpoint) {
		final IWatch watch = watches.get(watchpoint.getLocation());
		if (watch instanceof final ISubContainerWatch subContainerWatch) {
			try {
				updateWatchSubElements(subContainerWatch, watchpoint.isWatchSubElements());
			} catch (final DebugException e) {
				ILog.get().warn("Cannot update watch for watchpoint: " + watchpoint, e); //$NON-NLS-1$
			}
		}
	}

	/**
	 * Switch watching the sub-elements of a watch on or off, also for watches
	 * without a watchpoint, e.g. internal FBs. A watch that is no longer part of
	 * the watches of this device is ignored, e.g. an internal FB whose parent
	 * stopped watching its sub-elements.
	 *
	 * @param watch            The watch
	 * @param watchSubElements Whether to watch the sub-elements
	 * @throws DebugException if the watches cannot be updated in the target
	 */
	public void updateWatchSubElements(final ISubContainerWatch watch, final boolean watchSubElements)
			throws DebugException {
		if (!containsWatch(watches.values(), watch)) {
			return;
		}
		watch.removeWatch();
		watch.setWatchSubElements(watchSubElements);
		watch.addWatch();
		getPrimaryDebugTarget().updateWatches(true);
	}

	private static boolean containsWatch(final Collection<? extends IWatch> candidates, final IWatch watch) {
		// compare identities: the watches of an internal FB in two instances are equal
		return candidates.stream().anyMatch(candidate -> candidate == watch
				|| (candidate instanceof final IContainerWatch container
						&& containsWatch(container.getSubWatches(), watch)));
	}

	@Override
	public String getName() {
		return device.getName();
	}

	@Override
	public IDeploymentDebugTarget getDebugTarget() {
		return this;
	}

	public DeploymentDebugTarget getPrimaryDebugTarget() {
		return (DeploymentDebugTarget) super.getDebugTarget();
	}

	public Device getDevice() {
		return device;
	}

	public String getProfile() {
		return profile;
	}

	public String getMgrID() {
		return mgrID;
	}

	@Override
	public ILaunch getLaunch() {
		return getPrimaryDebugTarget().getLaunch();
	}

	@Override
	public AutomationSystem getSystem() {
		return device.getAutomationSystem();
	}

	public IDeviceManagementExecutorService getDeviceManagementExecutorService() {
		return deviceManagementExecutor;
	}

	public Duration getPollingInterval() {
		return pollingInterval;
	}

	public boolean isAllowTerminate() {
		return allowTerminate;
	}

	@Override
	public boolean canTerminate() {
		return !deviceManagementExecutor.isTerminated() && allowTerminate;
	}

	@Override
	public boolean isTerminated() {
		return terminate && deviceManagementExecutor.isTerminated();
	}

	@Override
	public boolean canDisconnect() {
		return !isDisconnected();
	}

	@Override
	public boolean isDisconnected() {
		return !terminate && deviceManagementExecutor.isTerminated();
	}

	public boolean isAlive() {
		return !deviceManagementExecutor.isShutdown() && deviceManagementExecutor.isConnected();
	}

	@Override
	public boolean supportsStorageRetrieval() {
		return false;
	}

	@Override
	public IMemoryBlock getMemoryBlock(final long startAddress, final long length) throws DebugException {
		throw createUnsupportedOperationException();
	}

	@Override
	public IProcess getProcess() {
		return null;
	}

	@Override
	public IThread[] getThreads() {
		return resources.values().toArray(IThread[]::new);
	}

	@Override
	public boolean hasThreads() {
		return isAlive() && !resources.isEmpty();
	}
}
