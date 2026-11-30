/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH, Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Mario Kastner
 *   	- initial API and implementation and/or initial documentation
 *   Michael Oberlehner
 *   	- pass the online catalogue to the Manage Libraries wizard
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.ui.editors.manifest;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LinkedLibrary;
import org.eclipse.fordiac.ide.library.model.library.Dependencies;
import org.eclipse.fordiac.ide.library.model.library.Required;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.provider.ILibraryProvider;
import org.eclipse.fordiac.ide.library.provider.ILibraryProvider.LibraryDescriptor;
import org.eclipse.fordiac.ide.library.provider.OfflineLibraryProvider;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.eclipse.fordiac.ide.library.ui.Messages;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.controls.VersionRangeCellEditor;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.operations.RemoveElementOperation;
import org.eclipse.fordiac.ide.library.ui.wizards.ManageLibraryWizard;
import org.eclipse.fordiac.ide.library.ui.wizards.UnifiedLibraryImportWizard;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.jface.dialogs.IMessageProvider;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.TreeColumnLayout;
import org.eclipse.jface.viewers.CellEditor;
import org.eclipse.jface.viewers.CellLabelProvider;
import org.eclipse.jface.viewers.ColumnViewerEditor;
import org.eclipse.jface.viewers.ColumnViewerEditorActivationEvent;
import org.eclipse.jface.viewers.ColumnViewerEditorActivationStrategy;
import org.eclipse.jface.viewers.ColumnWeightData;
import org.eclipse.jface.viewers.EditingSupport;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.StyledCellLabelProvider;
import org.eclipse.jface.viewers.StyledString;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.jface.viewers.TreeViewerColumn;
import org.eclipse.jface.viewers.TreeViewerEditor;
import org.eclipse.jface.viewers.ViewerCell;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.forms.IManagedForm;
import org.eclipse.ui.forms.IMessageManager;
import org.eclipse.ui.forms.widgets.FormToolkit;

class DependencyPage extends ManifestEditorPage<Dependencies> {

	private final ILibraryProvider offlineLibraryProvider = new OfflineLibraryProvider();
	private final OnlineLibraryProvider onlineLibraryProvider = new OnlineLibraryProvider();
	private final List<ILibraryProvider> libraryProviders = List.of(offlineLibraryProvider, onlineLibraryProvider);

	private static final Comparator<LibraryDescriptor> VERSION_DESCENDING = Comparator
			.comparing(LibraryDescriptor::version).reversed();

	private static final String REFRESH_STATUS_MESSAGE_KEY = "org.eclipse.fordiac.ide.library.ui.editors.manifest.DependencyPage.refresh"; //$NON-NLS-1$

	private TreeViewer treeViewer;

	/**
	 * Maps symbolic names of linked libraries to Version Strings
	 */
	private final Map<String, String> linkedLibVersions = new HashMap<>();

	protected DependencyPage(final ManifestEditor editor, final String id, final String title) {
		super(editor, id, title);
	}

	@Override
	protected void createPageContent(final Composite parent, final FormToolkit toolkit, final IManagedForm form) {
		final Composite container = createContainer(parent, toolkit);

		if (isProjectManifest()) {
			createButtonBar(container, form);
			refreshLibraries(form);
		}
	}

	@Override
	protected Dependencies getModel() {
		return getManifestEditor().getManifest().getDependencies();
	}

	@Override
	public void refresh() {
		if (treeViewer == null || treeViewer.getControl().isDisposed()) {
			return;
		}
		final List<LibContainer> input = createViewerInput();
		if (input.equals(treeViewer.getInput())) {
			treeViewer.refresh();
		} else {
			final var selection = treeViewer.getStructuredSelection();
			treeViewer.setInput(input);
			treeViewer.expandAll();
			treeViewer.setSelection(selection);
		}
	}

	void refreshLinkedLibraryVersions() {
		if (treeViewer != null && !treeViewer.getControl().isDisposed() && isProjectManifest()) {
			collectLinkedLibraryVersions();
			refresh();
		}
	}

	private List<LibContainer> createViewerInput() {
		final Dependencies dependencies = getModel();
		if (dependencies == null) {
			return List.of(new LibContainer(TypeLibraryTags.STANDARD_LIB_FOLDER_NAME),
					new LibContainer(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME));
		}
		final Map<Boolean, List<Required>> libraries = dependencies.getRequired().stream()
				.collect(Collectors.partitioningBy(r -> isStandardLib(r.getSymbolicName())));

		return List.of(new LibContainer(TypeLibraryTags.STANDARD_LIB_FOLDER_NAME, libraries.get(Boolean.TRUE)),
				new LibContainer(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME, libraries.get(Boolean.FALSE)));
	}

	private Composite createContainer(final Composite parent, final FormToolkit toolkit) {
		final Composite container = new Composite(parent, SWT.NONE);
		container.setLayout(new GridLayout(2, false));

		GridDataFactory.fillDefaults().grab(true, true).align(SWT.FILL, SWT.FILL).applyTo(container);

		toolkit.adapt(container);

		final Composite tableComposite = toolkit.createComposite(container);
		tableComposite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

		final TreeColumnLayout columnLayout = new TreeColumnLayout();
		tableComposite.setLayout(columnLayout);

		treeViewer = new TreeViewer(tableComposite, SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE);

		configureCommonColumns(columnLayout);

		if (isProjectManifest()) {
			configureProjectManifestColumns(columnLayout);
			collectLinkedLibraryVersions();
		}

		// do not compute dependencies
		offlineLibraryProvider.refresh(new NullProgressMonitor(), false);

		treeViewer.getTree().setHeaderVisible(true);
		treeViewer.getTree().setLinesVisible(true);
		treeViewer.setContentProvider(contentProvider);

		final Composite buttons = toolkit.createComposite(container);
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.TOP, false, false));
		GridLayoutFactory.fillDefaults().applyTo(buttons);

		if (isProjectManifest()) {
			final Button importButton = toolkit.createButton(buttons, Messages.ManifestEditor_ImportLibraries,
					SWT.PUSH);
			importButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
			importButton.addListener(SWT.Selection, _ -> {
				final ManifestEditor editor = getManifestEditor();
				UnifiedLibraryImportWizard.openDialog(editor.getProject(), editor.getSite().getShell());
			});
		}

		final Button removeButton = toolkit.createButton(buttons, Messages.ManifestEditor_TableRemove, SWT.PUSH);
		removeButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		removeButton.setEnabled(false);
		removeButton.addListener(SWT.Selection, _ -> removeDependency());

		final ColumnViewerEditorActivationStrategy activationStrategy = new ColumnViewerEditorActivationStrategy(
				treeViewer) {
			@Override
			protected boolean isEditorActivationEvent(final ColumnViewerEditorActivationEvent event) {
				return (event.eventType == ColumnViewerEditorActivationEvent.TRAVERSAL)
						|| (event.eventType == ColumnViewerEditorActivationEvent.MOUSE_DOUBLE_CLICK_SELECTION)
						|| (event.eventType == ColumnViewerEditorActivationEvent.PROGRAMMATIC);
			}
		};

		TreeViewerEditor.create(treeViewer, activationStrategy, ColumnViewerEditor.DEFAULT);

		treeViewer.addSelectionChangedListener(_ -> removeButton
				.setEnabled(treeViewer.getStructuredSelection().getFirstElement() instanceof Required));

		treeViewer.getTree().addKeyListener(new KeyAdapter() {
			@Override
			public void keyPressed(final KeyEvent event) {
				if (event.keyCode == SWT.DEL && removeButton.isEnabled()) {
					removeDependency();
				}
			}
		});

		treeViewer.setInput(createViewerInput());
		treeViewer.expandAll();

		return container;

	}

	private void removeDependency() {
		final Object selection = treeViewer.getStructuredSelection().getFirstElement();

		if (selection instanceof final Required required) {
			execute(new RemoveElementOperation<>(Messages.ManifestEditor_DependencyRemove, getModel().getRequired(),
					required));
		}
	}

	private void createButtonBar(final Composite parent, final IManagedForm form) {
		final Composite buttonBar = new Composite(parent, SWT.NONE);
		buttonBar.setLayoutData(new GridData(SWT.END, SWT.CENTER, false, false));

		final GridLayout layout = new GridLayout(2, false);
		buttonBar.setLayout(layout);

		final Button refreshButton = new Button(buttonBar, SWT.PUSH);
		refreshButton.setText(Messages.ManifestEditor_RefreshLibraries);
		refreshButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false));
		refreshButton.addListener(SWT.Selection, _ -> refreshLibraries(form));

		final Button manageLibrariesButton = new Button(buttonBar, SWT.PUSH);
		manageLibrariesButton.setText(Messages.ManageLibraryWizard_Label);
		manageLibrariesButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false));
		// the wizard reuses the library sources of this page instead of loading their catalogues again
		manageLibrariesButton.addListener(SWT.Selection,
				_ -> ManageLibraryWizard.openDialog(getManifestEditor().getProject(),
						getEditor().getSite().getShell(), onlineLibraryProvider));
	}

	private static boolean isStandardLib(final String symbolicName) {
		return LibraryManager.INSTANCE.getStandardLibraries().containsKey(symbolicName);
	}

	private void collectLinkedLibraryVersions() {
		linkedLibVersions.clear();
		final IProject project = getManifestEditor().getProject();
		if (project == null) {
			return;
		}
		try {
			LinkedLibrary.getAll(project, null)
					.forEach(lib -> linkedLibVersions.putIfAbsent(lib.getSymbolicName(), lib.getVersion().toString()));
		} catch (final CoreException e) {
			ILog.get().error(e.getMessage(), e);
		}

	}

	private String getUsedVersion(final String symbolicName) {
		return linkedLibVersions.getOrDefault(symbolicName, ""); //$NON-NLS-1$
	}

	private void configureCommonColumns(final TreeColumnLayout layout) {
		// symbolic name column
		final TreeViewerColumn symbolicNameColumn = new TreeViewerColumn(treeViewer, SWT.NONE);
		symbolicNameColumn.getColumn().setText(Messages.ManifestEditor_SymbolicName);
		symbolicNameColumn.setLabelProvider(createLabelProvider(Required::getSymbolicName, cell -> {
			if (cell.getElement() instanceof

			LibContainer(final String name, final List<Required> children)) {
				cell.setText(MessageFormat.format("{0} ({1})", name, Integer.valueOf(children.size()))); //$NON-NLS-1$
			}
		}, false));

		// version range column
		final TreeViewerColumn versionRangeColumn = new TreeViewerColumn(treeViewer, SWT.NONE);
		versionRangeColumn.getColumn().setText(Messages.ManifestEditor_VersionRange);
		versionRangeColumn.setLabelProvider(createLabelProvider(Required::getVersion, null, true));
		versionRangeColumn.setEditingSupport(new EditingSupport(treeViewer) {
			private final CellEditor editor = new VersionRangeCellEditor(treeViewer.getTree());

			@Override
			protected void setValue(final Object element, final Object value) {
				if (element instanceof final Required required) {
					final String version = value.toString();

					setTextValue(Messages.ManifestEditor_VersionRange, required::getVersion, required::setVersion,
							version);
				}
			}

			@Override
			protected Object getValue(final Object element) {
				if (element instanceof final Required req) {
					return req.getVersion();
				}
				return ""; //$NON-NLS-1$
			}

			@Override
			protected CellEditor getCellEditor(final Object element) {
				return editor;
			}

			@Override
			protected boolean canEdit(final Object element) {
				return element instanceof Required;
			}
		});

		// define column width ratios
		layout.setColumnData(symbolicNameColumn.getColumn(), new ColumnWeightData(40));
		layout.setColumnData(versionRangeColumn.getColumn(), new ColumnWeightData(30));
	}

	private void configureProjectManifestColumns(final TreeColumnLayout layout) {
		// active version column
		final TreeViewerColumn activeVersionColumn = new TreeViewerColumn(treeViewer, SWT.NONE);
		activeVersionColumn.getColumn().setText(Messages.ManifestEditor_Used);
		activeVersionColumn
				.setLabelProvider(createLabelProvider(req -> getUsedVersion(req.getSymbolicName()), null, false));

		// latest version in range column
		final TreeViewerColumn latestInRangeColumn = new TreeViewerColumn(treeViewer, SWT.NONE);
		latestInRangeColumn.getColumn().setText(Messages.ManifestEditor_LatestInRange);
		latestInRangeColumn.setLabelProvider(createLabelProvider(req -> {
			if (!VersionComparator.isValidRange(req.getVersion())) {
				return ""; //$NON-NLS-1$
			}
			final org.osgi.framework.VersionRange range = VersionComparator.parseVersionRange(req.getVersion());
			return libraryProviders.stream().map(provider -> provider.getLatest(req.getSymbolicName(), range))
					.flatMap(Optional::stream).sorted(VERSION_DESCENDING).map(lib -> lib.version().toString())
					.findFirst().orElse(""); //$NON-NLS-1$
		}, null, false));

		// latest overall version column
		final TreeViewerColumn latestColumn = new TreeViewerColumn(treeViewer, SWT.NONE);
		latestColumn.getColumn().setText(Messages.ManifestEditor_Latest);
		latestColumn.setLabelProvider(createLabelProvider(req -> libraryProviders.stream()
				.map(provider -> provider.getLatest(req.getSymbolicName())).flatMap(Optional::stream)
				.sorted(VERSION_DESCENDING).map(lib -> lib.version().toString()).findFirst().orElse(""), null, false) //$NON-NLS-1$
		);

		layout.setColumnData(activeVersionColumn.getColumn(), new ColumnWeightData(20));
		layout.setColumnData(latestInRangeColumn.getColumn(), new ColumnWeightData(20));
		layout.setColumnData(latestColumn.getColumn(), new ColumnWeightData(20));
	}

	private final ITreeContentProvider contentProvider = new ITreeContentProvider() {

		@Override
		public boolean hasChildren(final Object element) {
			if (element instanceof final Collection<?> list) {
				return !list.isEmpty();
			}
			if (element instanceof final LibContainer container) {
				return !container.children().isEmpty();
			}
			return false;
		}

		@Override
		public Object getParent(final Object element) {
			return null;
		}

		@Override
		public Object[] getElements(final Object inputElement) {
			if (inputElement instanceof final Collection<?> list) {
				return list.toArray();
			}
			if (inputElement instanceof final LibContainer container) {
				return container.children().toArray();
			}
			return new Object[0];
		}

		@Override
		public Object[] getChildren(final Object parentElement) {
			if (parentElement instanceof final Collection<?> list) {
				return list.toArray();
			}
			if (parentElement instanceof final LibContainer desc) {
				return desc.children().toArray();
			}
			return new Object[0];
		}
	};

	private void refreshLibraries(final IManagedForm form) {
		final IMessageManager messageManager = form.getMessageManager();

		messageManager.addMessage(REFRESH_STATUS_MESSAGE_KEY, Messages.ManifestEditor_RefreshLibraries + " ...", //$NON-NLS-1$
				null, IMessageProvider.INFORMATION);

		final Job job = new Job(Messages.ManageLibraryWizard_LoadRemoteVersions) {
			@Override
			protected IStatus run(final IProgressMonitor monitor) {
				final IStatus status = onlineLibraryProvider.refresh(monitor, false);

				Display.getDefault().asyncExec(() -> {
					if (treeViewer == null || treeViewer.getTree().isDisposed()) {
						return;
					}

					final int severity = toMessageProviderSeverity(status.getSeverity());
					if (severity == IMessageProvider.NONE) {
						messageManager.removeMessage(REFRESH_STATUS_MESSAGE_KEY);
					} else {
						messageManager.addMessage(REFRESH_STATUS_MESSAGE_KEY, getMessage(status), null, severity);
					}

					final Dependencies dependencies = getModel();
					if (dependencies != null) {
						treeViewer.update(dependencies.getRequired().toArray(), null);
					}
				});
				return Status.OK_STATUS;
			}
		};

		job.setUser(false);
		job.schedule();
	}

	private static String getMessage(final IStatus status) {
		if (status.isMultiStatus()) {
			final int severity = status.getSeverity();
			return Arrays.stream(status.getChildren()).filter(child -> child.matches(severity)).map(IStatus::getMessage)
					.collect(Collectors.joining(System.lineSeparator()));
		}
		return status.getMessage();
	}

	private CellLabelProvider createLabelProvider(final Function<Required, String> textProvider,
			final Consumer<ViewerCell> containerUpdater, final boolean editable) {

		return new StyledCellLabelProvider() {

			@Override
			public void update(final ViewerCell cell) {
				if (cell.getElement() instanceof final Required required) {
					updateRequiredCell(cell, required);
				} else {
					clearRequiredStyle(cell);
					cell.setText(""); //$NON-NLS-1$

					if (containerUpdater != null) {
						containerUpdater.accept(cell);
					}
				}

				super.update(cell);
			}

			private void updateRequiredCell(final ViewerCell cell, final Required required) {
				clearRequiredStyle(cell);

				final String text = textProvider.apply(required);
				if (!editable) {
					final StyledString styledText = new StyledString(text, StyledString.QUALIFIER_STYLER);
					cell.setText(styledText.getString());
					cell.setStyleRanges(styledText.getStyleRanges());
				} else {
					cell.setText(text);
				}

				if (highlightElement(required)) {
					final Display display = cell.getControl().getDisplay();
					cell.setBackground(display.getSystemColor(SWT.COLOR_INFO_BACKGROUND));
					cell.setForeground(display.getSystemColor(SWT.COLOR_RED));
					cell.setStyleRanges(null);
				}
			}

			private static void clearRequiredStyle(final ViewerCell cell) {
				cell.setBackground(null);
				cell.setForeground(null);
				cell.setStyleRanges(null);
			}

			private boolean highlightElement(final Required required) {
				final var res = getManifestEditor().getValidationResult();
				return targets(res, required);
			}
		};
	}

	record LibContainer(String name, List<Required> children) {
		LibContainer(final String name) {
			this(name, new ArrayList<>());
		}
	}

}
