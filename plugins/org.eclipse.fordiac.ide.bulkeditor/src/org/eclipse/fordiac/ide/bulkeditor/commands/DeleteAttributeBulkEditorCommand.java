/*******************************************************************************
 * Copyright (c) 2025 Primetals Technologies Austria GmbH, Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Sebastian Hollersbacher - initial API and implementation and/or initial documentation
 *   Michael Oberlehner - delete instance attributes of typed subapps
 *******************************************************************************/
package org.eclipse.fordiac.ide.bulkeditor.commands;

import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.fordiac.ide.bulkeditor.nattable.BulkEditorNatTable;
import org.eclipse.fordiac.ide.model.commands.ScopedCommand;
import org.eclipse.fordiac.ide.model.commands.delete.DeleteAttributeCommand;
import org.eclipse.fordiac.ide.model.commands.delete.DeleteOverrideAttributeCommand;
import org.eclipse.fordiac.ide.model.libraryElement.Attribute;
import org.eclipse.fordiac.ide.model.libraryElement.ConfigurableObject;
import org.eclipse.fordiac.ide.model.libraryElement.OverrideAttribute;
import org.eclipse.fordiac.ide.model.libraryElement.TypedSubApp;
import org.eclipse.gef.commands.Command;

public class DeleteAttributeBulkEditorCommand extends Command implements ScopedCommand {

	private final BulkEditorNatTable table;
	private final Attribute attribute;
	private final Command deletCommand;

	public DeleteAttributeBulkEditorCommand(final BulkEditorNatTable table, final ConfigurableObject configurableObject,
			final Attribute attribute) {
		this.table = table;
		this.attribute = attribute;
		// instance attributes are stored in getOverrideAttributes() of the typed subapp, not in getAttributes()
		this.deletCommand = attribute instanceof final OverrideAttribute overrideAttribute
				&& configurableObject instanceof final TypedSubApp typedSubApp
						? new DeleteOverrideAttributeCommand(typedSubApp, overrideAttribute)
						: new DeleteAttributeCommand(configurableObject, attribute);
	}

	@Override
	public boolean canExecute() {
		return deletCommand.canExecute() && table.getCurrentList() != null;
	}

	@Override
	public void execute() {
		table.getCurrentList().remove(attribute);
		deletCommand.execute();
	}

	@Override
	public void redo() {
		table.getCurrentList().remove(attribute);
		deletCommand.redo();
	}

	@Override
	public void undo() {
		deletCommand.undo();
		table.getCurrentList().add(attribute);
	}

	@Override
	public Set<EObject> getAffectedObjects() {
		return deletCommand instanceof final ScopedCommand scopedCommand ? scopedCommand.getAffectedObjects()
				: Set.of();
	}
}
