/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH, MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Mario Kastner - initial API and implementation and/or initial documentation
 *   Andrii Kozhushko - apply library changes only if all targets are available
 *******************************************************************************/
package org.eclipse.fordiac.ide.library;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.fordiac.ide.library.LibraryManager.DownloadSources;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

public class LibraryChange {

	public enum ChangeType {
		REMOVE, UPDATE, DOWNGRADE, NOP, ADD
	}

	private final String symbolicName;
	private final String currentVersion;
	private String targetVersion;
	private ChangeType type;
	private Map<String, VersionRange> plannedDependencies;

	public static LibraryChange createChange(final String symbolicName, final String currentVersion,
			final String targetVersion) {
		final int result = new VersionComparator().compare(currentVersion, targetVersion);
		if (result == 0) {
			return new LibraryChange(symbolicName, currentVersion, targetVersion, ChangeType.NOP);
		}
		return result < 0 ? new LibraryChange(symbolicName, currentVersion, targetVersion, ChangeType.UPDATE)
				: new LibraryChange(symbolicName, currentVersion, targetVersion, ChangeType.DOWNGRADE);
	}

	public static LibraryChange createAdd(final String symbolicName, final String version) {
		return new LibraryChange(symbolicName, Version.emptyVersion.toString(), version, ChangeType.ADD);
	}

	public static LibraryChange createRemove(final String symbolicName, final String version) {
		return new LibraryChange(symbolicName, version, Version.emptyVersion.toString(), ChangeType.REMOVE);
	}

	public static LibraryChange createEmpty(final String symbolicName, final String version) {
		return new LibraryChange(symbolicName, version, Version.emptyVersion.toString(), ChangeType.NOP);
	}

	public LibraryChange(final String symbolicName, final String currentVersion, final String targetVersion,
			final ChangeType type) {
		this.symbolicName = symbolicName;
		this.currentVersion = currentVersion;
		this.targetVersion = targetVersion;
		this.type = type;
	}

	public String getSymbolicName() {
		return symbolicName;
	}

	public String getCurrentVersion() {
		return currentVersion;
	}

	public String getTargetVersion() {
		return targetVersion;
	}

	public void setTargetVersion(final String targetVersion) {
		this.targetVersion = targetVersion;
	}

	public void setType(final ChangeType type) {
		this.type = type;
	}

	/**
	 * Returns the dependencies the plan showed for the target version.
	 *
	 * @return the dependencies by symbolic name of the required library, or
	 *         {@code null} if they are not checked when the change is applied
	 */
	public Map<String, VersionRange> getPlannedDependencies() {
		return plannedDependencies;
	}

	/**
	 * Sets the dependencies the plan showed for the target version. A version is
	 * only installed by {@link #performChanges} if it declares these dependencies,
	 * so that the user installs what was shown.
	 *
	 * @param plannedDependencies the dependencies by symbolic name of the required
	 *                            library, or {@code null} if they are not checked
	 */
	public void setPlannedDependencies(final Map<String, VersionRange> plannedDependencies) {
		this.plannedDependencies = plannedDependencies;
	}

	public ChangeType getType() {
		return this.type;
	}

	public String getText() {
		return switch (getType()) {
		case REMOVE: {
			yield Messages.LibraryChange_Remove;
		}
		case UPDATE: {
			yield MessageFormat.format(Messages.LibraryChange_Update, getTargetVersion());
		}
		case DOWNGRADE: {
			yield MessageFormat.format(Messages.LibraryChange_Downgrade, getTargetVersion());
		}
		case NOP: {
			yield Messages.LibraryChange_Select + " .."; //$NON-NLS-1$
		}
		default:
			yield ""; //$NON-NLS-1$
		};
	}

	public String getDescription() {
		switch (this.getType()) {
		case REMOVE:
			return MessageFormat.format(Messages.LibraryChange_Remove_fullText, getSymbolicName());
		case UPDATE:
			return MessageFormat.format(Messages.LibraryChange_Update_fullText, getSymbolicName(), getCurrentVersion(),
					getTargetVersion());
		case DOWNGRADE:
			return MessageFormat.format(Messages.LibraryChange_Downgrade_fullText, getSymbolicName(),
					getCurrentVersion(), getTargetVersion());
		case ADD:
			return MessageFormat.format(Messages.LibraryChange_Add_fullText, getSymbolicName(), getTargetVersion());
		default:
			break;
		}
		return ""; //$NON-NLS-1$
	}

	/**
	 * Applies the changes to the linked libraries of the project.
	 *
	 * <p>
	 * All target versions are resolved and checked for importability before any
	 * linked library of the project is changed. A target is the version in the
	 * workspace library folder, otherwise the version that the first library source
	 * listing it delivers: it is downloaded and extracted into the workspace
	 * library folder, if the archive contains this library and version. The
	 * downloaded archive, or the installed version, has to declare the dependencies
	 * the plan showed (see {@link #setPlannedDependencies}). If a target cannot be
	 * obtained or fails the import check (the library folder and the 4diac nature
	 * of the project), no link of the project is removed or replaced. The error of
	 * a target that cannot be obtained names the cause, if one is reported; the
	 * error of the import check names none. Versions that were installed into the
	 * workspace library folder for other changes of the plan stay there, unlinked.
	 * If the operation is cancelled before linking starts, it throws an
	 * {@link OperationCanceledException} and changes no link. The deletion of a
	 * link honours a cancel as well, so a cancel while linking can stop the
	 * operation with the earlier changes applied.
	 *
	 * <p>
	 * Linking itself is not transactional: if creating the links of a library
	 * fails, for example because of an I/O error, the changes applied before it
	 * remain. Only the link of that library is put back as it was: a link that was
	 * created for it is removed, and the replaced version is linked again. If that
	 * fails too, the library is left without a link, or, if a link cannot even be
	 * removed, in a state the user has to check. If a replaced link was removed or
	 * changed, the error says which of these happened.
	 *
	 * @param changes the changes in the order they are applied
	 * @param project the project to change
	 * @param monitor progress monitor
	 * @throws CoreException              if a library is linked twice (nothing is
	 *                                    changed), a target cannot be obtained or
	 *                                    fails the import check, or a link cannot
	 *                                    be changed
	 * @throws OperationCanceledException if the monitor is cancelled before linking
	 *                                    starts (nothing is changed), or while
	 *                                    linking (the earlier changes remain)
	 */
	public static void performChanges(final List<LibraryChange> changes, final IProject project,
			final IProgressMonitor monitor) throws CoreException {
		final SubMonitor progress = SubMonitor.convert(monitor, 2 * changes.size() + 1);

		final Map<String, LinkedLibrary> linkedLibraries = getLinkedLibraries(project, progress.split(1));

		// resolve all targets first, by the position of the change
		final DownloadSources sources = new DownloadSources();
		final List<java.net.URI> targets = new ArrayList<>(changes.size());
		for (final LibraryChange change : changes) {
			if (progress.isCanceled()) {
				throw new OperationCanceledException();
			}

			progress.subTask(change.getDescription());

			java.net.URI target = null;
			if (change.getType() == ChangeType.ADD || change.getType() == ChangeType.UPDATE
					|| change.getType() == ChangeType.DOWNGRADE) {
				target = resolveTarget(change, project, sources, progress.split(1));
			} else {
				progress.worked(1);
			}
			targets.add(target);
		}
		// a cancel is checked here, before the first link is changed. Linking deletes
		// links with IFolder.delete(true, monitor), which honours a cancel: one while
		// linking can leave the earlier changes applied
		if (progress.isCanceled()) {
			throw new OperationCanceledException();
		}

		for (int i = 0; i < changes.size(); i++) {
			final LibraryChange change = changes.get(i);

			progress.subTask(change.getDescription());

			switch (change.getType()) {
			case REMOVE -> removeLibrary(linkedLibraries.get(change.getSymbolicName()), progress.newChild(1));
			case ADD -> linkLibrary(change, null, project, targets.get(i), progress.newChild(1));
			case UPDATE, DOWNGRADE -> linkLibrary(change, linkedLibraries.get(change.getSymbolicName()), project,
					targets.get(i), progress.newChild(1));
			default -> progress.worked(1);
			}
		}
	}

	/**
	 * @return the linked libraries of the project by symbolic name
	 * @throws CoreException if a library is linked twice
	 */
	private static Map<String, LinkedLibrary> getLinkedLibraries(final IProject project, final IProgressMonitor monitor)
			throws CoreException {
		final Map<String, LinkedLibrary> libraries = new HashMap<>();
		for (final LinkedLibrary library : LinkedLibrary.getAll(project, monitor).toList()) {
			final LinkedLibrary other = libraries.putIfAbsent(library.getSymbolicName(), library);
			if (other != null) {
				throw new CoreException(Status.error(MessageFormat.format(Messages.LibraryChange_LinkedTwice,
						library.getSymbolicName(), other.getFolder().getProjectRelativePath(),
						library.getFolder().getProjectRelativePath())));
			}
		}
		return libraries;
	}

	private static void removeLibrary(final LinkedLibrary linkedLibrary, final IProgressMonitor monitor)
			throws CoreException {
		if (linkedLibrary != null && linkedLibrary.isValid()) {
			linkedLibrary.getFolder().delete(true, monitor);
		}
	}

	/**
	 * Resolves the target version of the change, without changing a linked library.
	 *
	 * @return the URI of the extracted library
	 * @throws CoreException              if the version is not available or fails
	 *                                    the import check
	 * @throws OperationCanceledException if the monitor is cancelled
	 */
	private static java.net.URI resolveTarget(final LibraryChange change, final IProject project,
			final DownloadSources sources, final IProgressMonitor monitor) throws CoreException {
		final ResolveNode node = LibraryManager.INSTANCE.resolveRequestedVersion(project, change.getSymbolicName(),
				new Version(change.getTargetVersion()), sources, change.getPlannedDependencies(), monitor);

		if (!node.isValid()) {
			if (monitor.isCanceled()) {
				throw new OperationCanceledException();
			}
			throw notAvailable(change, node.getError());
		}
		final java.net.URI libUri = node.getUri();
		if (!LibraryManager.INSTANCE.isImportable(project, libUri)) {
			throw importError(change);
		}
		return libUri;
	}

	/**
	 * Links the resolved target version of the change.
	 *
	 * <p>
	 * If the replaced link is in the same folder of the project as the new one (the
	 * normal update), the new version is linked first and replaces the old link in
	 * place. If the replaced link is in the other folder (standard or external
	 * libraries), it is removed before the new version is imported: while both
	 * links exist the types of the library are registered twice and are lost when
	 * the old link is deleted.
	 *
	 * <p>
	 * An import makes two links, for the types and for the manifest, and can fail
	 * after the first one. The link of this library is then put back as it was: a
	 * link that the import created is removed, and a replaced version whose link
	 * was removed or changed is linked again. It is linked like any import, so it
	 * goes to the folder that fits the location of the replaced link; a half link
	 * that the import leaves in another folder, or that a failed restore leaves, is
	 * removed. A link of another library in the same folder of the project that the
	 * import replaced is not put back. If the import failed with an exception, the
	 * error has it as its cause. After a replaced link was removed or changed it
	 * also says what is linked now, and if a link cannot be removed, that the
	 * previous state could not be restored. There is no rollback of the earlier
	 * changes; the import check of the resolution phase makes a failing import
	 * unlikely, but does not exclude it.
	 */
	private static void linkLibrary(final LibraryChange change, final LinkedLibrary replaced, final IProject project,
			final java.net.URI libUri, final SubMonitor progress) throws CoreException {
		final IFolder target = LibraryManager.INSTANCE.linkFolder(project, libUri, change.getSymbolicName());
		final java.net.URI previousLink = linkLocation(target);
		final boolean otherFolder = replaced != null && !replaced.getFolder().equals(target);
		final java.net.URI replacedUri = replaced != null ? libraryUri(replaced) : null;
		// a restore links into the folder that the import chooses for the location of
		// the replaced link, which need not be the folder of that link
		final IFolder restoreFolder = replacedUri != null
				? LibraryManager.INSTANCE.linkFolder(project, replacedUri, change.getSymbolicName())
				: target;
		final java.net.URI restorePreviousLink = linkLocation(restoreFolder);
		if (otherFolder) {
			removeLibrary(replaced, progress);
		}
		final AtomicReference<Exception> failure = new AtomicReference<>();
		if (tryImport(project, libUri, failure::set)) {
			return;
		}
		// a link of the type folder that this import created is not left behind
		boolean cleanedUp = previousLink != null || unlink(target);
		if (replaced == null && !cleanedUp) {
			throw importError(change, Messages.LibraryChange_ImportFailedNotRemoved, failure.get());
		}
		if (replaced == null || !otherFolder && Objects.equals(previousLink, linkLocation(target))) {
			// nothing was replaced, or the old link is still in place
			throw importError(change, failure.get());
		}
		if (!restoreFolder.equals(target)) {
			// the restore does not replace what the import left in this folder
			cleanedUp &= unlinkChanged(target, previousLink);
		}
		// a failure of the restore is logged, the error keeps the first failure
		final AtomicReference<Exception> restoreFailure = new AtomicReference<>();
		final boolean restored = replacedUri != null && tryImport(project, replacedUri, restoreFailure::set);
		if (!restored) {
			if (replacedUri != null && restoreFailure.get() == null) {
				ILog.get().warn("The library at " + replacedUri + " could not be linked again"); //$NON-NLS-1$ //$NON-NLS-2$
			}
			cleanedUp &= unlink(replaced.getFolder());
			cleanedUp &= unlinkChanged(restoreFolder, restorePreviousLink);
		}
		if (!cleanedUp) {
			throw importError(change, Messages.LibraryChange_ImportFailedIncomplete, failure.get());
		}
		throw importError(change,
				restored ? Messages.LibraryChange_ImportFailedRestored : Messages.LibraryChange_ImportFailedUnlinked,
				failure.get());
	}

	/**
	 * Imports a library without changing the manifest of the project. A runtime
	 * exception is a failed import as well, so that the links can be put back.
	 */
	private static boolean tryImport(final IProject project, final java.net.URI libUri,
			final Consumer<Exception> failure) {
		try {
			return LibraryManager.INSTANCE.importLibrary(project, libUri, false, false, failure);
		} catch (final RuntimeException e) {
			ILog.get().error("Cannot import library at " + libUri, e); //$NON-NLS-1$
			failure.accept(e);
			return false;
		}
	}

	/** @return the location the folder is linked to, or {@code null} */
	private static java.net.URI linkLocation(final IFolder folder) {
		return folder.isLinked() ? folder.getRawLocationURI() : null;
	}

	/**
	 * Removes the link of a library.
	 *
	 * @return whether the folder is not linked any more
	 */
	private static boolean unlink(final IFolder folder) {
		try {
			if (folder.isLinked()) {
				folder.delete(true, null);
			}
		} catch (final CoreException | RuntimeException e) {
			ILog.get().error("Cannot remove the library link " + folder.getFullPath(), e); //$NON-NLS-1$
		}
		return !folder.isLinked();
	}

	/**
	 * Removes the link of a library if the folder does not have the link it had
	 * before.
	 *
	 * @param before the location the folder was linked to, or {@code null}
	 * @return whether the folder has that link or is not linked any more
	 */
	private static boolean unlinkChanged(final IFolder folder, final java.net.URI before) {
		return Objects.equals(before, linkLocation(folder)) || unlink(folder);
	}

	/**
	 * The folder of the library a link of the project refers to: the link is to the
	 * type folder of the library.
	 *
	 * @return the URI of the library folder, or {@code null} if the link is not
	 *         valid, and so is not removed
	 */
	private static java.net.URI libraryUri(final LinkedLibrary linked) {
		return linked.isValid() ? linked.getFolder().getRawLocationURI().resolve(".") : null; //$NON-NLS-1$
	}

	/**
	 * @param cause the reason why the version could not be installed, as the
	 *              sources reported it, or {@code null} or empty if no source
	 *              offers the version
	 */
	private static CoreException notAvailable(final LibraryChange change, final String cause) {
		if (cause == null || cause.isBlank()) {
			return new CoreException(Status.error(MessageFormat.format(Messages.LibraryChange_NotAvailable,
					change.getSymbolicName(), change.getTargetVersion())));
		}
		// the reports of the sources are separated by " | "
		return new CoreException(Status.error(MessageFormat.format(Messages.LibraryChange_NotInstalled,
				change.getSymbolicName(), change.getTargetVersion(), cause.replaceFirst("^\\s*\\|\\s*", "")))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static CoreException importError(final LibraryChange change) {
		return new CoreException(Status.error(MessageFormat.format("Error while importing Library {0} - {1}", //$NON-NLS-1$
				change.getSymbolicName(), change.getTargetVersion())));
	}

	/**
	 * @param cause the failure of the import, or {@code null}
	 * @return the error of {@link #importError(LibraryChange)} with its cause
	 */
	private static CoreException importError(final LibraryChange change, final Exception cause) {
		return new CoreException(Status.error(importError(change).getMessage(), cause));
	}

	/**
	 * @param message the message for the state the link of the library is in
	 * @param cause   the failure of the import, or {@code null}
	 */
	private static CoreException importError(final LibraryChange change, final String message, final Exception cause) {
		return new CoreException(Status.error(MessageFormat.format(message, change.getSymbolicName(),
				change.getTargetVersion(), change.getCurrentVersion()), cause));
	}

}
