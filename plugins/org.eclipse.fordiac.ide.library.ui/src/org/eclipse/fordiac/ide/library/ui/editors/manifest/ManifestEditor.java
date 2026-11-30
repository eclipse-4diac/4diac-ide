/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner
 *   	- initial API and implementation and/or initial documentation
 *   Mario Kastner
 *   	- redesign of manifest editor
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.ui.editors.manifest;

import java.text.MessageFormat;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.commands.operations.IOperationHistoryListener;
import org.eclipse.core.commands.operations.IUndoContext;
import org.eclipse.core.commands.operations.IUndoableOperation;
import org.eclipse.core.commands.operations.ObjectUndoContext;
import org.eclipse.core.commands.operations.OperationHistoryEvent;
import org.eclipse.core.commands.operations.OperationHistoryFactory;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Path;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryValidation;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.ui.Messages;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.IURIEditorInput;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.forms.editor.FormEditor;
import org.eclipse.ui.forms.editor.IFormPage;
import org.eclipse.ui.ide.IGotoMarker;

public class ManifestEditor extends FormEditor implements IGotoMarker {

	private final IUndoContext undoContext = new ObjectUndoContext(this);

	private static final String DEPENDENCY_PAGE_ID = "fordiac.ide.library.ui.editors.manifestEditorDependencyPage"; //$NON-NLS-1$
	private static final String PRODUCT_PAGE_ID = "fordiac.ide.library.ui.editors.manifestEditorProductPage"; //$NON-NLS-1$
	private static final String LIBRARY_PAGE_ID = "fordiac.ide.library.ui.editors.manifestEditorLibraryPage"; //$NON-NLS-1$
	private static final IPath LINKED_MANIFEST_PATH = new Path(LibraryManager.MANIFEST);

	private Manifest manifest;
	private Manifest savedManifest;
	private Manifest dismissedDiskManifest;
	private List<Diagnostic> validationResult;

	private IUndoableOperation savePosition;
	private boolean dirty;
	private boolean diskDialogOpen;

	@Override
	public void init(final IEditorSite site, final IEditorInput input) throws PartInitException {
		super.init(site, input);
		final Manifest loadedManifest = loadManifest(input);
		if (loadedManifest == null) {
			throw new PartInitException(MessageFormat.format(Messages.ManifestEditor_OpenError, input.getName()));
		}
		setLoadedManifest(loadedManifest);
		ResourcesPlugin.getWorkspace().addResourceChangeListener(resourceListener,
				IResourceChangeEvent.POST_BUILD | IResourceChangeEvent.POST_CHANGE);
		OperationHistoryFactory.getOperationHistory().addOperationHistoryListener(operationHistoryListener);
	}

	@Override
	public void dispose() {
		OperationHistoryFactory.getOperationHistory().removeOperationHistoryListener(operationHistoryListener);
		OperationHistoryFactory.getOperationHistory().dispose(getUndoContext(), true, true, true);
		ResourcesPlugin.getWorkspace().removeResourceChangeListener(resourceListener);
		super.dispose();
	}

	@Override
	protected void addPages() {
		validateModel();

		try {
			addPage(new ProductPage(this, PRODUCT_PAGE_ID, Messages.ManifestEditor_Product));
			addPage(new DependencyPage(this, DEPENDENCY_PAGE_ID, Messages.ManifestEditor_Dependencies));

			// do not create library editing page for library manifest
			if (ManifestHelper.isProject(manifest)) {
				addPage(new LibraryPage(this, LIBRARY_PAGE_ID, Messages.ManifestEditor_Library));
			}
		} catch (final PartInitException e) {
			ILog.get().error(e.getMessage(), e);
		}
	}

	@Override
	public int addPage(final IFormPage page) throws PartInitException {
		super.addPage(page);
		final int index = getPageCount() - 1;
		setPageImage(index, page.getTitleImage());
		return index;
	}

	@Override
	public void doSave(final IProgressMonitor monitor) {
		if (!isDirty() || diskDialogOpen) {
			return;
		}

		final Manifest diskManifest = readDiskManifest();
		if (diskManifest == null) {
			return;
		}
		if (!EcoreUtil.equals(savedManifest, diskManifest)) {
			offerReload(diskManifest);
			return;
		}

		dismissedDiskManifest = null;
		if (!ManifestHelper.saveManifest(manifest)) {
			showDiskError(Messages.ManifestEditor_SaveErrorTitle, Messages.ManifestEditor_SaveError);
			return;
		}

		savedManifest = EcoreUtil.copy(manifest);
		savePosition = OperationHistoryFactory.getOperationHistory().getUndoOperation(getUndoContext());
		dirty = false;
		firePropertyChange(PROP_DIRTY);
	}

	void checkForExternalChanges() {
		if (diskDialogOpen) {
			return;
		}

		final Manifest diskManifest = readDiskManifest();
		if (diskManifest == null) {
			return;
		}
		if (EcoreUtil.equals(savedManifest, diskManifest)) {
			dismissedDiskManifest = null;
		} else if (!isDirty()) {
			reloadManifest(diskManifest);
		} else if (!EcoreUtil.equals(dismissedDiskManifest, diskManifest)) {
			offerReload(diskManifest);
		}
	}

	private void offerReload(final Manifest diskManifest) {
		final MessageDialog dialog = new MessageDialog(getSite().getShell(), Messages.ManifestEditor_ReplaceTitle, null,
				Messages.ManifestEditor_ReplaceMessage, MessageDialog.WARNING, 1, Messages.ManifestEditor_Replace,
				Messages.ManifestEditor_KeepEditing);
		if (openDiskDialog(dialog) != Window.OK) {
			dismissedDiskManifest = diskManifest;
			return;
		}

		// The file may have changed again while the dialog was open.
		final Manifest latestManifest = readDiskManifest();
		if (latestManifest != null) {
			reloadManifest(latestManifest);
		}
	}

	private void reloadManifest(final Manifest loadedManifest) {
		final IFormPage activePage = getActivePageInstance();
		final String activePageId = activePage != null ? activePage.getId() : PRODUCT_PAGE_ID;

		// Pages and undo operations hold references to the previous model.
		while (getPageCount() > 0) {
			removePage(getPageCount() - 1);
		}
		OperationHistoryFactory.getOperationHistory().dispose(getUndoContext(), true, true, false);
		savePosition = null;
		setLoadedManifest(loadedManifest);
		addPages();
		setActivePage(findPage(activePageId) != null ? activePageId : PRODUCT_PAGE_ID);
		firePropertyChange(PROP_DIRTY);
	}

	private static Manifest loadManifest(final IEditorInput input) {
		return switch (input) {
		case final IFileEditorInput fileInput -> ManifestHelper.getManifest(fileInput.getFile());
		case final IURIEditorInput uriInput -> ManifestHelper.getManifest(URI.createURI(uriInput.getURI().toString()));
		default -> null;
		};
	}

	private Manifest readDiskManifest() {
		final IEditorInput input = getEditorInput();
		final Manifest diskManifest = loadManifest(input);
		if (diskManifest != null && diskManifest.eResource().getErrors().isEmpty()) {
			return diskManifest;
		}
		showDiskError(Messages.ManifestEditor_ReplaceTitle,
				MessageFormat.format(Messages.ManifestEditor_OpenError, input.getName()));
		return null;
	}

	private void showDiskError(final String title, final String message) {
		openDiskDialog(new MessageDialog(getSite().getShell(), title, null, message, MessageDialog.ERROR, 0,
				IDialogConstants.OK_LABEL));
	}

	private int openDiskDialog(final MessageDialog dialog) {
		// A modal dialog still dispatches queued workspace notifications.
		diskDialogOpen = true;
		try {
			return dialog.open();
		} finally {
			diskDialogOpen = false;
		}
	}

	private void setLoadedManifest(final Manifest loadedManifest) {
		manifest = loadedManifest;
		savedManifest = EcoreUtil.copy(manifest);
		dismissedDiskManifest = null;
		dirty = ManifestHelper.ensureProductInformation(manifest, ManifestHelper.getConfiguredAuthor(getProject()));
	}

	public void execute(final IUndoableOperation operation) {
		operation.addContext(getUndoContext());
		try {
			OperationHistoryFactory.getOperationHistory().execute(operation, null, null);
		} catch (final ExecutionException e) {
			ILog.get().error(e.getMessage(), e);
		}
	}

	public IUndoContext getUndoContext() {
		return undoContext;
	}

	public List<Diagnostic> getValidationResult() {
		return validationResult;
	}

	private void validateModel() {
		validationResult = flatten(LibraryValidation.validate(manifest)).toList();

		getPages().forEach(page -> {
			page.updateValidation(validationResult);
			page.refresh();
		});
	}

	private Stream<ManifestEditorPage<?>> getPages() {
		return pages.stream().filter(ManifestEditorPage.class::isInstance).map(ManifestEditorPage.class::cast);
	}

	@Override
	public boolean isDirty() {
		return dirty;
	}

	@Override
	public void doSaveAs() {
		// Save As is not supported.
	}

	@Override
	public boolean isSaveAsAllowed() {
		return false;
	}

	public Manifest getManifest() {
		return manifest;
	}

	public IProject getProject() {
		if (getEditorInput() instanceof final IFileEditorInput input && input.getFile() != null) {
			return input.getFile().getProject();
		}
		return null;
	}

	@Override
	public void gotoMarker(final IMarker marker) {
		final EObject markerElement = resolveModelElement(marker);

		if (markerElement == null) {
			return;
		}

		getPages().filter(p -> p.containsElement(markerElement)).findFirst().ifPresent(p -> setActivePage(p.getId()));
	}

	private static Stream<Diagnostic> flatten(final Stream<Diagnostic> diagnostics) {
		return diagnostics.flatMap(
				diagnostic -> Stream.concat(Stream.of(diagnostic), flatten(diagnostic.getChildren().stream())));
	}

	private EObject resolveModelElement(final IMarker marker) {
		final URI targetUri = FordiacErrorMarker.getTargetUri(marker);
		final Resource resource = manifest != null ? manifest.eResource() : null;

		if (resource == null || targetUri == null || !targetUri.hasFragment()) {
			return null;
		}

		if (!targetUri.trimFragment().equals(resource.getURI())) {
			return null;
		}

		return resource.getEObject(targetUri.fragment());
	}

	private final IOperationHistoryListener operationHistoryListener = event -> {
		final IUndoableOperation operation = event.getOperation();

		if (operation == null || !operation.hasContext(undoContext)) {
			return;
		}

		switch (event.getEventType()) {
		case OperationHistoryEvent.OPERATION_ADDED, OperationHistoryEvent.UNDONE, OperationHistoryEvent.REDONE,
				OperationHistoryEvent.OPERATION_REMOVED -> {
			final IUndoableOperation position = event.getHistory().getUndoOperation(undoContext);
			// An empty undo stack can also mean older edits were discarded.
			dirty = position == null ? !EcoreUtil.equals(manifest, savedManifest) : position != savePosition;
			firePropertyChange(PROP_DIRTY);
			validateModel();
		}
		default -> {
			// do nothing
		}
		}
	};

	private static boolean hasLinkedVersionChange(final IResourceDelta libraryRoot) {
		if (libraryRoot == null) {
			return false;
		}
		if (hasLinkChange(libraryRoot)) {
			return true;
		}
		for (final IResourceDelta library : libraryRoot.getAffectedChildren()) {
			if (library.getResource().getType() != IResource.FOLDER
					&& (library.getFlags() & IResourceDelta.TYPE) == 0) {
				continue;
			}
			final IResourceDelta linkedManifest = library.findMember(LINKED_MANIFEST_PATH);
			if (hasLinkChange(library) || (linkedManifest != null
					&& (hasLinkChange(linkedManifest) || (linkedManifest.getFlags() & IResourceDelta.CONTENT) != 0))) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasLinkChange(final IResourceDelta delta) {
		return delta.getKind() != IResourceDelta.CHANGED || (delta.getFlags()
				& (IResourceDelta.REPLACED | IResourceDelta.LOCAL_CHANGED | IResourceDelta.TYPE)) != 0;
	}

	private final IResourceChangeListener resourceListener = new IResourceChangeListener() {
		private final IPath externalLibPath = new Path(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		private final IPath stdLibPath = new Path(TypeLibraryTags.STANDARD_LIB_FOLDER_NAME);

		@Override
		public void resourceChanged(final IResourceChangeEvent event) {
			final IResourceDelta rootDelta = event.getDelta();
			if (rootDelta == null) {
				return;
			}

			final boolean postChange = event.getType() == IResourceChangeEvent.POST_CHANGE;
			final boolean manifestChanged = postChange && hasManifestChange(rootDelta);

			final IProject project = getProject();
			final IResourceDelta projectDelta = project != null ? rootDelta.findMember(project.getFullPath()) : null;
			final IResourceDelta externalDelta = projectDelta != null ? projectDelta.findMember(externalLibPath) : null;
			final IResourceDelta standardDelta = projectDelta != null ? projectDelta.findMember(stdLibPath) : null;

			final boolean linkedVersionsChanged = postChange
					&& (hasLinkedVersionChange(externalDelta) || hasLinkedVersionChange(standardDelta));

			final boolean libraryBuildChanged = !postChange && (externalDelta != null || standardDelta != null);
			if (!manifestChanged && !linkedVersionsChanged && !libraryBuildChanged) {
				return;
			}

			final Display display = getSite().getShell().getDisplay();

			if (display.isDisposed()) {
				return;
			}

			display.asyncExec(() -> {
				if (getContainer() == null || getContainer().isDisposed()) {
					return;
				}

				final IFormPage dependencyPage = linkedVersionsChanged ? findPage(DEPENDENCY_PAGE_ID) : null;
				if (manifestChanged) {
					checkForExternalChanges();
				}
				if (dependencyPage instanceof final DependencyPage page && page == findPage(DEPENDENCY_PAGE_ID)) {
					page.refreshLinkedLibraryVersions();
				}
				if (libraryBuildChanged) {
					getPages().forEach(ManifestEditorPage::refresh);
				}
			});
		}

		private boolean hasManifestChange(final IResourceDelta rootDelta) {
			if (!(getEditorInput() instanceof final IFileEditorInput input)) {
				return false;
			}
			final IResourceDelta delta = rootDelta.findMember(input.getFile().getFullPath());
			return delta != null && (delta.getKind() != IResourceDelta.CHANGED
					|| (delta.getFlags() & (IResourceDelta.CONTENT | IResourceDelta.REPLACED)) != 0);
		}
	};

}
