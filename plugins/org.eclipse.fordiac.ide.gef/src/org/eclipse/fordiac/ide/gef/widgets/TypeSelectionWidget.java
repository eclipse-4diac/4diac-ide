/*******************************************************************************
 * Copyright (c) 2021 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Sebastian Hollersbacher
 *     - initial API and implementation and/or initial documentation
 *******************************************************************************/

package org.eclipse.fordiac.ide.gef.widgets;

import java.util.function.Consumer;

import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.StructuredType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes;
import org.eclipse.fordiac.ide.model.helpers.ImportHelper;
import org.eclipse.fordiac.ide.model.libraryElement.ConfigurableFB;
import org.eclipse.fordiac.ide.model.libraryElement.ConfigurableObject;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.ITypedElement;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.ui.editors.DataTypeDropdown;
import org.eclipse.fordiac.ide.model.ui.widgets.ITypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.OpenStructMenu;
import org.eclipse.fordiac.ide.ui.FordiacMessages;
import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.CellEditor;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnViewerToolTipSupport;
import org.eclipse.jface.viewers.ColumnWeightData;
import org.eclipse.jface.viewers.ICellModifier;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.ui.views.properties.tabbed.TabbedPropertySheetWidgetFactory;

public class TypeSelectionWidget {
	private static final String TYPE = "TYPE"; //$NON-NLS-1$

	private final TabbedPropertySheetWidgetFactory widgetFactory;
	private final Consumer<String> handleSelectionChanged;

	private ConfigurableObject configurableObject;
	private ITypeSelectionContentProvider contentProvider;

	private Composite composite;
	private TableViewer tableViewer;
	private Button openEditorButton;

	private boolean typeChangeEnabled;

	public TypeSelectionWidget(final TabbedPropertySheetWidgetFactory widgetFactory,
			final Consumer<String> handleSelectionChanged) {
		this.widgetFactory = widgetFactory;
		this.handleSelectionChanged = handleSelectionChanged;
	}

	public TabbedPropertySheetWidgetFactory getWidgetFactory() {
		return widgetFactory;
	}

	public ITypeSelectionContentProvider getContentProvider() {
		return contentProvider;
	}

	public void createControls(final Composite parent) {
		composite = getWidgetFactory().createComposite(parent);
		final GridLayout gridLayout = new GridLayout(2, false);
		gridLayout.marginWidth = 0;
		gridLayout.marginHeight = 0;
		composite.setLayout(gridLayout);
		composite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false));

		tableViewer = createTableViewer(composite);
		tableViewer.setColumnProperties(new String[] { TYPE });
		tableViewer.setContentProvider(ArrayContentProvider.getInstance());
		tableViewer.setCellModifier(new ICellModifier() {
			@Override
			public void modify(final Object element, final String property, final Object value) {
				if (TYPE.equals(property) && (element != null) && !((TableItem) element).getData().equals(value)) {
					disableOpenEditorForAnyType();
					handleSelectionChanged.accept(value.toString());
				}
			}

			@Override
			public Object getValue(final Object element, final String property) {
				return TYPE.equals(property) ? element : null;
			}

			@Override
			public boolean canModify(final Object element, final String property) {
				return typeChangeEnabled;
			}
		});

		openEditorButton = new Button(composite, SWT.PUSH);
		openEditorButton.setText(FordiacMessages.OPEN_TYPE_EDITOR_MESSAGE);
		openEditorButton.addListener(SWT.Selection, _ -> {
			DataType dataType = null;
			dataType = getDataTypeForOpenButton(dataType);

			if ((dataType != null) && (dataType.getTypeEntry() != null)) {
				OpenStructMenu.openStructEditor(dataType.getTypeEntry().getFile());
			}
		});
	}

	protected DataType getDataTypeForOpenButton(DataType dataType) {
		if (configurableObject instanceof final ConfigurableFB configFb) {
			dataType = configFb.getDataType();
		} else if (configurableObject instanceof final IInterfaceElement iel) {
			dataType = iel.getType();
		}
		return dataType;
	}

	public void setEditable(final boolean enabled) {
		typeChangeEnabled = enabled;
	}

	public void initialize(final ConfigurableObject type, final ITypeSelectionContentProvider contentProvider,
			final ITreeContentProvider treeContentProvider) {
		this.configurableObject = type;
		this.contentProvider = contentProvider;
		tableViewer.setCellEditors(new CellEditor[] {
				new DataTypeDropdown(this::getTypeLibrary, contentProvider, treeContentProvider, tableViewer) });
	}

	public void refresh() {
		tableViewer.setInput(new String[] { switch (configurableObject) {
		case final ConfigurableFB configurableFB when configurableFB.getDataType() == null ->
			IecTypes.GenericTypes.ANY.getName();
		case final ConfigurableFB configurableFB ->
			ImportHelper.deresolveImport(configurableFB.getDataType(), configurableFB);
		case final ITypedElement typedElement -> typedElement.getFullTypeName();
		default -> ""; //$NON-NLS-1$
		} });
		disableOpenEditorForAnyType();
	}

	private static TableViewer createTableViewer(final Composite parent) {
		final Composite tableComposite = new Composite(parent, SWT.NONE);
		tableComposite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false));
		final TableColumnLayout tableLayout = new TableColumnLayout();
		tableComposite.setLayout(tableLayout);

		final TableViewer viewer = new TableViewer(tableComposite, SWT.NO_SCROLL | SWT.BORDER);
		final Table table = viewer.getTable();
		table.setLinesVisible(false);
		table.setHeaderVisible(false);
		final TableColumn column = new TableColumn(table, SWT.NONE);
		tableLayout.setColumnData(column, new ColumnWeightData(100, 150));
		viewer.setLabelProvider(new ColumnLabelProvider() {
			@Override
			public String getToolTipText(final Object element) {
				final String typeName = getText(element);
				return typeName.isEmpty() ? null : typeName;
			}
		});
		ColumnViewerToolTipSupport.enableFor(viewer);

		return viewer;
	}

	private void disableOpenEditorForAnyType() {
		if (configurableObject instanceof final ConfigurableFB configurableFb) {
			openEditorButton.setEnabled(isNonGenericStructType(configurableFb.getDataType()));
		} else if (configurableObject instanceof Event) {
			((GridLayout) composite.getLayout()).numColumns = 1;
			openEditorButton.dispose();
			tableViewer.getTable().requestLayout();
		} else if (configurableObject instanceof final VarDeclaration varDecl) {
			final DataType dtp = varDecl.getType();
			openEditorButton.setEnabled((dtp instanceof StructuredType) && !IecTypes.GenericTypes.isAnyType(dtp)); // $NON-NLS-1$
		}
	}

	private static boolean isNonGenericStructType(final DataType dataType) {
		return dataType instanceof StructuredType && !"ANY_STRUCT".contentEquals(dataType.getName()); //$NON-NLS-1$
	}

	protected TypeLibrary getTypeLibrary() {
		return TypeLibraryManager.INSTANCE.getTypeLibraryFromContext(configurableObject);
	}

	public Composite getControl() {
		return composite;
	}
}
