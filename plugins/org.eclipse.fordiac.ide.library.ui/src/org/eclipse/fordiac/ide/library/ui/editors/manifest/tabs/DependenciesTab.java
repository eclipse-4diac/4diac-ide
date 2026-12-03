/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH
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
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.ui.editors.manifest.tabs;

import org.eclipse.core.commands.operations.IUndoableOperation;
import org.eclipse.emf.common.util.ECollections;
import org.eclipse.emf.common.util.EList;
import org.eclipse.fordiac.ide.library.model.library.Exports;
import org.eclipse.fordiac.ide.library.model.library.Library;
import org.eclipse.fordiac.ide.library.model.library.Required;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.ui.Messages;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.ManifestEditorPage;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.controls.TableControl;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.controls.VersionRangeCellEditor;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.operations.AddElementOperation;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.operations.RemoveElementOperation;
import org.eclipse.fordiac.ide.library.ui.editors.manifest.operations.SetValueOperation;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.viewers.TextCellEditor;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.forms.widgets.FormToolkit;

public final class DependenciesTab {

	private final ManifestEditorPage<Exports> page;
	private final TableControl dependencyTable;

	private Library library;

	public DependenciesTab(final Composite parent, final FormToolkit toolkit, final ManifestEditorPage<Exports> page) {

		this.page = page;

		dependencyTable = new TableControl(parent, toolkit);
		dependencyTable.setAddHandler(this::addDependency);
		dependencyTable.setRemoveHandler(this::removeDependency);

		createColumns();
	}

	public Control getControl() {
		return dependencyTable.getControl();
	}

	public void setInput(final Library library) {
		this.library = library;
		dependencyTable.setInput(getDependencies());
		dependencyTable.setEnabled(library != null);
	}

	public void refresh() {
		dependencyTable.getViewer().refresh();
	}

	private void createColumns() {
		final TableViewerColumn nameColumn = dependencyTable.createColumn(Messages.ManifestEditor_SymbolicName, 60);

		nameColumn.setLabelProvider(
				TableControl.createLabelProvider(Required.class, Required::getSymbolicName, this::hasError));

		nameColumn.setEditingSupport(TableControl.createEditingSupport(dependencyTable.getViewer(), page,
				Required.class, Required::getSymbolicName, this::createModifyNameOperation,
				new TextCellEditor(dependencyTable.getViewer().getTable())));

		final TableViewerColumn versionColumn = dependencyTable.createColumn(Messages.ManifestEditor_VersionRange, 40);

		versionColumn.setLabelProvider(
				TableControl.createLabelProvider(Required.class, Required::getVersion, this::hasError));

		versionColumn.setEditingSupport(TableControl.createEditingSupport(dependencyTable.getViewer(), page,
				Required.class, Required::getVersion, this::createModifyVersionOperation,
				new VersionRangeCellEditor(dependencyTable.getViewer().getTable())));
	}

	private boolean hasError(final Required required) {
		return ManifestEditorPage.targets(page.getManifestEditor().getValidationResult(), required);
	}

	private void addDependency() {
		final Library selectedLibrary = library;
		if (selectedLibrary == null) {
			return;
		}

		final Required required = ManifestHelper.createRequired("dependency", "1.0.0"); //$NON-NLS-1$ //$NON-NLS-2$

		if (selectedLibrary.getDependencies() == null) {
			page.execute(new SetValueOperation<>(Messages.ManifestEditor_DependencyAdd,
					selectedLibrary::getDependencies, selectedLibrary::setDependencies,
					ManifestHelper.createDependencies(required)));
		} else {
			page.execute(new AddElementOperation<>(Messages.ManifestEditor_DependencyAdd, getDependencies(), required));
		}

		dependencyTable.getViewer().setSelection(new StructuredSelection(required), true);
	}

	private void removeDependency() {
		final Object selection = dependencyTable.getViewer().getStructuredSelection().getFirstElement();

		if (selection instanceof final Required required) {
			page.execute(new RemoveElementOperation<>(Messages.ManifestEditor_DependencyRemove, getDependencies(),
					required));
		}
	}

	private EList<Required> getDependencies() {
		return library != null && library.getDependencies() != null ? library.getDependencies().getRequired()
				: ECollections.emptyEList();
	}

	private IUndoableOperation createModifyNameOperation(final Required dependency, final String value) {
		return new SetValueOperation<>(Messages.ManifestEditor_DependencyName, dependency::getSymbolicName,
				dependency::setSymbolicName, value);
	}

	private IUndoableOperation createModifyVersionOperation(final Required dependency, final String value) {
		return new SetValueOperation<>(Messages.ManifestEditor_DependencyVersion, dependency::getVersion,
				dependency::setVersion, value);
	}
}
