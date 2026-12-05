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
 *   Sebastian Hollersbacher - initial API and implementation and/or initial documentation
 *   Michael Oberlehner - add content assist to query nodes
 *******************************************************************************/
package org.eclipse.fordiac.ide.bulkeditor.query.policies;

import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.fordiac.ide.bulkeditor.commands.ChangeQueryFeatureCommand;
import org.eclipse.fordiac.ide.bulkeditor.query.editparts.QueryDirectEditManager;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryNodeFigure.EditableValue;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FieldConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.QueryPackage;
import org.eclipse.gef.commands.Command;
import org.eclipse.gef.commands.CompoundCommand;
import org.eclipse.gef.editpolicies.DirectEditPolicy;
import org.eclipse.gef.requests.DirectEditRequest;

/** Changes the value of a query element edited in the label of its node. */
public class QueryDirectEditPolicy extends DirectEditPolicy {

	@Override
	protected Command getDirectEditCommand(final DirectEditRequest request) {
		if (request.getDirectEditFeature() instanceof final EditableValue editableValue
				&& request.getCellEditor().getValue() instanceof final String value) {
			if (QueryDirectEditManager.hasAcceptedDeclaration(request.getCellEditor())
					&& editableValue.element() instanceof final FieldConstraint field) {
				final CompoundCommand command = new CompoundCommand();
				addChange(command, field, editableValue.attribute(), value);
				addChange(command, field, QueryPackage.Literals.FIELD_CONSTRAINT__WHOLE_WORD, false);
				addChange(command, field, QueryPackage.Literals.FIELD_CONSTRAINT__REGEX, false);
				addChange(command, field, QueryPackage.Literals.FIELD_CONSTRAINT__ENTIRE, true);
				return command.isEmpty() ? null : command.unwrap();
			}
			if (!value.equals(editableValue.getText())) {
				return new ChangeQueryFeatureCommand(editableValue.element(), editableValue.attribute(), value);
			}
		}
		return null;
	}

	private static void addChange(final CompoundCommand command, final FieldConstraint field,
			final EStructuralFeature feature, final Object value) {
		if (!value.equals(field.eGet(feature))) {
			command.add(new ChangeQueryFeatureCommand(field, feature, value));
		}
	}

	@Override
	protected void showCurrentEditValue(final DirectEditRequest request) {
		if (request.getDirectEditFeature() instanceof final EditableValue editableValue
				&& request.getCellEditor().getValue() instanceof final String value) {
			editableValue.label().setText(value);
		}
	}
}
