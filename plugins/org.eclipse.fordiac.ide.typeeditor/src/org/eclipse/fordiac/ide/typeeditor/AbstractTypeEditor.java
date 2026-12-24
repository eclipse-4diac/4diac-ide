/*******************************************************************************
 * Copyright (c) 2008, 2026 Profactor GmbH, TU Wien ACIN, fortiss GmbH,
 *                          Johannes Kepler University, Linz,
 *                          Primetals Technologies Austria GmbH
 *                          Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Gerhard Ebenhofer, Alois Zoitl, Ingo Hegny, Monika Wenger
 *        - initial API and implementation and/or initial documentation
 *   Peter Gsellmann - incorporating simple fb
 *   Daniel Lindhuber, Bianca Wiesmayr - cleanup
 *   Patrick Aigner  - change dialog integration
 *   Alois Zoitl     - extracted and generalized from FBTypeEditor
 *   Martin Erich Jobst - use library element provider
 *******************************************************************************/
package org.eclipse.fordiac.ide.typeeditor;

import java.lang.reflect.InvocationTargetException;
import java.text.MessageFormat;
import java.util.Collection;
import java.util.Objects;

import org.eclipse.core.commands.operations.UndoContext;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.runtime.Adapters;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.SafeRunner;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.fordiac.ide.application.editors.FBNetworkEditor;
import org.eclipse.fordiac.ide.gef.commands.OperationHistoryCommandStack;
import org.eclipse.fordiac.ide.model.libraryElement.Algorithm;
import org.eclipse.fordiac.ide.model.libraryElement.ErrorLibraryElement;
import org.eclipse.fordiac.ide.model.libraryElement.FBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.FBType;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElement;
import org.eclipse.fordiac.ide.model.libraryElement.Method;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.search.dialog.AbstractTypeEntryDataHandler;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.ui.annotation.GraphicalAnnotationModel;
import org.eclipse.fordiac.ide.model.ui.editors.LibraryElementActivationListener;
import org.eclipse.fordiac.ide.model.ui.editors.LibraryElementProvider;
import org.eclipse.fordiac.ide.model.ui.editors.LibraryElementStateListener;
import org.eclipse.fordiac.ide.typeeditor.internal.TypeEditorPageFactory;
import org.eclipse.fordiac.ide.ui.editors.EditorUtils;
import org.eclipse.fordiac.ide.ui.editors.FordiacFormEditor;
import org.eclipse.fordiac.ide.ui.widget.SelectionTabbedPropertySheetPage;
import org.eclipse.gef.GraphicalViewer;
import org.eclipse.gef.commands.CommandStack;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.IPageLayout;
import org.eclipse.ui.ISelectionListener;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.actions.WorkspaceModifyOperation;
import org.eclipse.ui.ide.IGotoMarker;
import org.eclipse.ui.texteditor.ITextEditor;
import org.eclipse.ui.views.contentoutline.ContentOutline;
import org.eclipse.ui.views.properties.IPropertySheetPage;
import org.eclipse.ui.views.properties.PropertySheet;
import org.eclipse.ui.views.properties.tabbed.ITabbedPropertySheetPageContributor;
import org.eclipse.xtext.ui.editor.XtextEditor;

public abstract class AbstractTypeEditor extends FordiacFormEditor
		implements IGotoMarker, ITabbedPropertySheetPageContributor, ISelectionListener {

	private static TypeEditorPageFactory typeEditorPageFactory = new TypeEditorPageFactory();

	private final OperationHistoryCommandStack commandStack = new OperationHistoryCommandStack();
	private final LibraryElementStateListener elementStateListener = new EditorStateListener();
	private LibraryElementActivationListener activationListener;
	private Collection<ITypeEditorPage> editorPages;
	private boolean readOnly = false;
	private Composite mainComposite;

	@Override
	protected void addPages() {
		editorPages = typeEditorPageFactory.getEditors(getType());
		for (final ITypeEditorPage typeEditorPage : editorPages) {
			try {
				final int index = addPage(typeEditorPage, getEditorInput());
				setPageText(index, typeEditorPage.getTitle());
				setPageImage(index, typeEditorPage.getTitleImage());
			} catch (final PartInitException e) {
				ILog.get().error(e.getMessage(), e);
			}
		}
	}

	@Override
	public void createPartControl(final Composite parent) {
		mainComposite = parent;
		createEditorContent();
	}

	private void createEditorContent() {
		if (isValidLibraryElement(getType())) {
			if (getTypeEntry() != null && getTypeEntry().getFile() != null && getTypeEntry().getFile().isReadOnly()) {
				readOnly = true;
				// create read only banner
				final Composite composite = new Composite(mainComposite, SWT.NONE);
				GridLayoutFactory.fillDefaults().applyTo(composite);
				GridDataFactory.fillDefaults().applyTo(composite);

				final Label label = new Label(composite, SWT.NONE);
				label.setText(Messages.TypeEditor_ReadOnly);
				label.setBackground(JFaceResources.getColorRegistry().get("org.eclipse.fordiac.ide.gef.warningColor")); //$NON-NLS-1$
				label.setFont(JFaceResources.getFont(JFaceResources.HEADER_FONT));
				GridDataFactory.fillDefaults().align(SWT.FILL, SWT.TOP).grab(true, false).applyTo(label);

				final Composite newParent = new Composite(composite, SWT.NONE);
				GridDataFactory.fillDefaults().align(SWT.FILL, SWT.FILL).grab(true, true).applyTo(newParent);

				super.createPartControl(newParent);
			} else {
				super.createPartControl(mainComposite);
			}
		} else {
			showLoadErrorMessage(mainComposite);
		}
	}

	@Override
	protected IEditorSite createSite(final IEditorPart editor) {
		if (editor instanceof ITextEditor) {
			return new TypeTextMultiPageEditorSite(this, editor);
		}
		return new TypeMultiPageEditorSite(this, editor);
	}

	protected abstract AbstractTypeEntryDataHandler<? extends TypeEntry> createTypeEntryDataHandler();

	@Override
	public void dispose() {
		if (null != getSite()) {
			getSite().getWorkbenchWindow().getSelectionService().removeSelectionListener(this);
		}

		getCommandStack().dispose();

		if (activationListener != null) {
			activationListener.dispose();
			activationListener = null;
		}

		super.dispose();

		LibraryElementProvider.INSTANCE.disconnect(getEditorInput());
		LibraryElementProvider.INSTANCE.removeLibraryElementStateListener(elementStateListener);
	}

	@Override
	public void doSave(final IProgressMonitor monitor) {
		if (null != getTypeEntry()) {
			if (readOnly) {
				doSaveAs();
				return;
			}
			doSaveInternal(monitor);
		}
	}

	@Override
	public void doSaveAs() {
		// currently we do not allow any save as of types
	}

	private void doSaveInternal(final IProgressMonitor monitor) {
		// child text editors may use a TextEditor which is having a root scheduling
		// rule
		final WorkspaceModifyOperation operation = new WorkspaceModifyOperation(
				getTypeEntry().getFile().getWorkspace().getRoot()) {
			@Override
			protected void execute(final IProgressMonitor monitor)
					throws CoreException, InvocationTargetException, InterruptedException {
				// allow each editor to save back changes before saving to file
				getEditorPages().stream().filter(IEditorPart::isDirty)
						.forEach(editorPart -> SafeRunner.run(() -> editorPart.doSave(monitor)));
				LibraryElementProvider.INSTANCE.saveLibraryElement(getEditorInput(), monitor);
			}
		};
		try {
			operation.run(monitor);
		} catch (final InvocationTargetException e) {
			ILog.get().error(e.getMessage(), e);
		} catch (final InterruptedException e) {
			ILog.get().error(e.getMessage(), e);
			Thread.currentThread().interrupt();
		}
	}

	public CommandStack getCommandStack() {
		return commandStack;
	}

	@Override
	public <T> T getAdapter(final Class<T> adapter) {
		if (adapter == LibraryElement.class) {
			return adapter.cast(getType());
		}
		if (adapter == CommandStack.class) {
			return adapter.cast(getCommandStack());
		}
		if (adapter == IPropertySheetPage.class) {
			return adapter.cast(new SelectionTabbedPropertySheetPage(this));
		}
		if (adapter == IGotoMarker.class) {
			return adapter.cast(this);
		}
		if (adapter == GraphicalAnnotationModel.class) {
			return adapter.cast(LibraryElementProvider.INSTANCE.getAnnotationModel(getEditorInput()));
		}
		if (isEditorActive()) {
			// we should only call super if the editor is active otherwise we may get
			// disposed errors
			T result = super.getAdapter(adapter);
			if (result == null && shouldCheckAllEditors(adapter)) {
				result = getEditorPages().stream().map(innerEditor -> Adapters.adapt(innerEditor, adapter))
						.filter(Objects::nonNull).findFirst().orElse(null);
			}
			return result;
		}
		return null;
	}

	protected Collection<ITypeEditorPage> getEditorPages() {
		return editorPages;
	}

	@Override
	public String getTitleToolTip() {
		final String tooltip = (getTypeEntry() != null) ? getTypeEntry().getFullTypeName() + "\n" : ""; //$NON-NLS-1$ //$NON-NLS-2$
		return tooltip + super.getTitleToolTip();
	}

	protected LibraryElement getType() {
		return LibraryElementProvider.INSTANCE.getLibraryElement(getEditorInput());
	}

	protected TypeEntry getTypeEntry() {
		final LibraryElement type = getType();
		return type != null ? type.getTypeEntry() : null;
	}

	@Override
	public void gotoMarker(final IMarker marker) {
		int i = 0;
		for (final ITypeEditorPage editorPart : getEditorPages()) {
			if (editorPart.isMarkerTarget(marker)) {
				setActivePage(i);
				editorPart.gotoMarker(marker);
				break;
			}
			i++;
		}
	}

	private void handleContentOutlineSelection(final IWorkbenchPart part, final ISelection selection) {
		if ((selection instanceof final IStructuredSelection sel) && !selection.isEmpty()) {
			final Object selectedElement = sel.getFirstElement();
			int i = 0;
			for (final ITypeEditorPage editorPart : getEditorPages()) {
				if (editorPart.outlineSelectionChanged(selectedElement)) {
					if (getActivePage() != i) {
						setActivePage(i);
					}
					// the property sheet needs the original part the selection came from!
					forwardSelectionToPropertySheet(part, selection);
					break;
				}
				i++;
			}
		}
	}

	private void forwardSelectionToPropertySheet(final IWorkbenchPart part, final ISelection selection) {
		final IWorkbenchPart propertySheetPart = getSite().getWorkbenchWindow().getActivePage()
				.findView(IPageLayout.ID_PROP_SHEET);
		if (propertySheetPart instanceof final PropertySheet propertySheet) {
			propertySheet.selectionChanged(part, selection);
		}
	}

	@Override
	public void init(final IEditorSite site, final IEditorInput editorInput) throws PartInitException {
		super.init(site, editorInput);
		site.getWorkbenchWindow().getSelectionService().addSelectionListener(this);
		LibraryElementProvider.INSTANCE.addLibraryElementStateListener(elementStateListener);
		activationListener = new LibraryElementActivationListener(this);
	}

	private boolean isEditorActive() {
		final int index = getActivePage();
		return index != -1 && !((CTabFolder) getContainer()).getItem(index).isDisposed();
	}

	@Override
	public boolean isSaveAsAllowed() {
		return false;
	}

	@Override
	protected void pageChange(final int newPageIndex) {
		super.pageChange(newPageIndex);
		getSite().getPage().getNavigationHistory().markLocation(this);
	}

	@Override
	public void selectionChanged(final IWorkbenchPart part, final ISelection selection) {
		if (this.equals(getSite().getPage().getActiveEditor()) && !(part instanceof PropertySheet)) {
			if (selection instanceof final StructuredSelection structSel
					&& structSel.getFirstElement() instanceof final URI uri) {
				final EObject selectedElement = getType().eResource().getEObject(uri.fragment());
				if (selectedElement instanceof FBType || selectedElement instanceof FBNetworkElement
						|| selectedElement instanceof Algorithm || selectedElement instanceof Method
						|| selectedElement instanceof VarDeclaration) {
					handleContentOutlineSelection(part, new StructuredSelection(selectedElement));
				}
			} else if (part instanceof ContentOutline) {
				// only update selection if it comes from the outline
				handleContentOutlineSelection(part, selection);
			}
		}
	}

	@Override
	protected void setInput(final IEditorInput input) {
		try {
			LibraryElementProvider.INSTANCE.disconnect(getEditorInput());
			LibraryElementProvider.INSTANCE.connect(input);
			commandStack.setUndoContext(LibraryElementProvider.INSTANCE.getUndoContext(input));
		} catch (final CoreException e) {
			ILog.get().error(e.getMessage(), e);
			commandStack.setUndoContext(new UndoContext());
		}
		setInputWithNotify(input);
		if (getEditorPages() != null && isValidLibraryElement(getType())) {
			getEditorPages().forEach(e -> e.setInput(input));
		}
		setPartName(TypeEntry.getTypeNameFromFileName(input.getName()));
	}

	public void showLoadErrorMessage(final Composite parent) {
		final boolean fileExists = getTypeEntry() != null && getTypeEntry().getFile() != null
				&& getTypeEntry().getFile().exists();

		final Composite composite = new Composite(parent, SWT.NONE);
		GridLayoutFactory.fillDefaults().numColumns(fileExists ? 3 : 2).applyTo(composite);
		GridDataFactory.fillDefaults().align(SWT.FILL, SWT.FILL).applyTo(composite);

		final Image image = Display.getDefault().getSystemImage(SWT.ICON_ERROR);
		final Label imageLabel = new Label(composite, SWT.NULL);
		image.setBackground(imageLabel.getBackground());
		imageLabel.setImage(image);
		GridDataFactory.fillDefaults().align(SWT.CENTER, SWT.BEGINNING).applyTo(imageLabel);

		final Label messageLabel = new Label(composite, SWT.NONE);
		messageLabel.setText(MessageFormat.format(Messages.TypeEditor_CouldNotLoadType, getEditorInput().getName()));
		GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).grab(false, false).applyTo(messageLabel);

		if (fileExists) {
			final Button textEditorButton = new Button(composite, SWT.NONE);
			textEditorButton.setText(Messages.TypeEditor_OpenTextEditor);
			textEditorButton.addListener(SWT.Selection, _ -> EditorUtils.openTextEditor(getEditorInput()));
		}
	}

	private static <T> boolean shouldCheckAllEditors(final Class<T> adapter) {
		return (adapter == ITextEditor.class) || (adapter == XtextEditor.class) || (adapter == FBNetworkEditor.class);
	}

	private static boolean isValidLibraryElement(final LibraryElement libElem) {
		return libElem != null && !(libElem instanceof ErrorLibraryElement);
	}

	protected class EditorStateListener implements LibraryElementStateListener {

		@Override
		public void elementDirtyStateChanged(final IEditorInput input, final boolean isDirty) {
			if (input.equals(getEditorInput())) {
				firePropertyChange(PROP_DIRTY);
			}
		}

		@Override
		public void elementContentReplaced(final IEditorInput input) {
			if (!input.equals(getEditorInput())) {
				return;
			}
			final var newType = LibraryElementProvider.INSTANCE.getLibraryElement(getEditorInput());
			commandStack.setUndoContext(LibraryElementProvider.INSTANCE.getUndoContext(getEditorInput()));

			if (!isValidLibraryElement(newType) || getPageCount() == 0) {
				// we have now an error type or had one before
				clearEditorContent();
				createEditorContent();
				mainComposite.layout(true, true);
			} else {
				getEditorPages().forEach(ITypeEditorPage::reloadType);
			}
			setPartName(newType != null ? newType.getName() : input.getName());

			if (isValidLibraryElement(newType)) {
				final var active = getActiveEditor();
				if (active instanceof final ITypeEditorPage page) {
					Display.getDefault()
							.asyncExec(() -> EditorUtils.refreshPropertySheetWithSelection(AbstractTypeEditor.this,
									active.getAdapter(GraphicalViewer.class), page.getSelectableObject()));
				}
			}
		}

		@Override
		public void elementDeleted(final IEditorInput input) {
			if (input.equals(getEditorInput())) {
				close(false);
			}
		}

		@Override
		public void elementMoved(final IEditorInput originalInput, final IEditorInput movedInput) {
			if (originalInput.equals(getEditorInput())) {
				setInput(movedInput);
				final var newType = getType();
				if (!isValidLibraryElement(newType) || getPageCount() == 0) {
					// we have now an error type or had one before
					clearEditorContent();
					createEditorContent();
					mainComposite.layout(true, true);
				} else {
					getEditorPages().forEach(ITypeEditorPage::reloadType);
				}
			}
		}

		private void clearEditorContent() {
			readOnly = false;
			for (int i = getPageCount() - 1; i >= 0; i--) {
				removePage(i);
			}
			pages.clear();
			editorPages = null;

			for (final Control child : mainComposite.getChildren()) {
				child.dispose();
			}
			mainComposite.layout(true, true);
		}
	}
}
