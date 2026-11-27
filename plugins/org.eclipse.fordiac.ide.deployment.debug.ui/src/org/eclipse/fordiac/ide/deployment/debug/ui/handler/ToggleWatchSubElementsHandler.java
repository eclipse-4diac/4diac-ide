/*******************************************************************************
 * Copyright (c) 2026 Martin Erich Jobst, Osoft e.U.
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
package org.eclipse.fordiac.ide.deployment.debug.ui.handler;

import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.expressions.IEvaluationContext;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.debug.core.DebugException;
import org.eclipse.debug.core.DebugPlugin;
import org.eclipse.fordiac.ide.deployment.debug.breakpoint.DeploymentWatchpoint;
import org.eclipse.fordiac.ide.deployment.debug.ui.Messages;
import org.eclipse.fordiac.ide.deployment.debug.ui.breakpoint.DeploymentWatchpointUtil;
import org.eclipse.fordiac.ide.deployment.debug.watch.DeploymentDebugWatchUtils;
import org.eclipse.fordiac.ide.deployment.debug.watch.ISubContainerWatch;
import org.eclipse.fordiac.ide.model.libraryElement.BlockFBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.CFBInstance;
import org.eclipse.fordiac.ide.model.libraryElement.ITypedElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.SubApp;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.ui.ISources;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.IElementUpdater;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.menus.UIElement;
import org.eclipse.ui.services.IEvaluationService;

public class ToggleWatchSubElementsHandler extends AbstractHandler implements IElementUpdater {

	@Override
	public Object execute(final ExecutionEvent event) throws ExecutionException {
		getWatches(HandlerUtil.getCurrentStructuredSelection(event))
				.forEachOrdered(watch -> toggleWatchSubElements(watch, event));
		return null;
	}

	private static void toggleWatchSubElements(final ISubContainerWatch watch, final ExecutionEvent event) {
		if (DeploymentDebugWatchUtils.isContainedInFBType(watch.getWatchedElement())) {
			// watchpoints cannot target elements of an FB type, e.g. internal FBs
			updateWatch(watch, event);
			return;
		}
		final IFile file = watch.getDebugTarget().getSystem().getTypeEntry().getFile();
		final Optional<DeploymentWatchpoint> watchpoint = DeploymentWatchpointUtil.findExistingWatchpoint(file,
				watch.getQualifiedName());
		if (watchpoint.isEmpty()) {
			createWatchpoint(file, watch.getWatchedElement(), event);
		} else {
			updateWatchpoint(watchpoint.get(), event);
		}
	}

	private static void createWatchpoint(final IResource resource, final ITypedElement element,
			final ExecutionEvent event) {
		try {
			final DeploymentWatchpoint watchpoint = new DeploymentWatchpoint(resource, element);
			watchpoint.setWatchSubElements(true);
			DebugPlugin.getDefault().getBreakpointManager().addBreakpoint(watchpoint);
		} catch (final CoreException e) {
			ErrorDialog.openError(HandlerUtil.getActiveShell(event), null, null, e.getStatus());
		}
	}

	private static void updateWatchpoint(final DeploymentWatchpoint watchpoint, final ExecutionEvent event) {
		try {
			watchpoint.setWatchSubElements(!watchpoint.isWatchSubElements());
		} catch (final CoreException e) {
			ErrorDialog.openError(HandlerUtil.getActiveShell(event), null, null, e.getStatus());
		}
	}

	private static void updateWatch(final ISubContainerWatch watch, final ExecutionEvent event) {
		try {
			watch.getDebugTarget().updateWatchSubElements(watch, !watch.isWatchSubElements());
		} catch (final DebugException e) {
			ErrorDialog.openError(HandlerUtil.getActiveShell(event), null, null, e.getStatus());
		}
	}

	@Override
	public void setEnabled(final Object evaluationContext) {
		setBaseEnabled(HandlerUtil.getVariable(evaluationContext,
				ISources.ACTIVE_CURRENT_SELECTION_NAME) instanceof final IStructuredSelection selection
				&& getWatches(selection).allMatch(ToggleWatchSubElementsHandler::isValidWatch));
	}

	private static boolean isValidWatch(final ISubContainerWatch watch) {
		return switch (watch.getWatchedElement()) {
		case final SubApp _ -> true;
		case final CFBInstance _ -> true;
		case final BlockFBNetworkElement bfbne when bfbne.getTypeEntry() != null
				&& LibraryElementPackage.Literals.BASE_FB_TYPE.isSuperTypeOf(bfbne.getTypeEntry().getTypeEClass()) ->
			true;
		default -> false;
		};
	}

	@Override
	public void updateElement(final UIElement element, final Map parameters) {
		final IEvaluationContext evaluationContext = PlatformUI.getWorkbench().getService(IEvaluationService.class)
				.getCurrentState();
		if (HandlerUtil.getVariable(evaluationContext,
				ISources.ACTIVE_CURRENT_SELECTION_NAME) instanceof final IStructuredSelection selection) {
			if (getWatches(selection).noneMatch(ISubContainerWatch::isWatchSubElements)) {
				element.setText(Messages.ToggleWatchSubElementsHandler_WatchSubElements);
			} else if (getWatches(selection).allMatch(ISubContainerWatch::isWatchSubElements)) {
				element.setText(Messages.ToggleWatchSubElementsHandler_RemoveSubElementWatches);
			}
		}
	}

	private static Stream<ISubContainerWatch> getWatches(final IStructuredSelection selection) {
		return selection.stream().filter(ISubContainerWatch.class::isInstance).map(ISubContainerWatch.class::cast);
	}
}
