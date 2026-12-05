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
package org.eclipse.fordiac.ide.bulkeditor.query.figures;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.eclipse.draw2d.Figure;
import org.eclipse.fordiac.ide.bulkeditor.QueryUIPreferenceConstants;
import org.eclipse.fordiac.ide.bulkeditor.query.QueryModelHelper;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Constraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FieldConstraint;
import org.eclipse.swt.graphics.Color;

/** Node of a constraint showing its field constraints, red if negated. */
public class QueryConstraintNodeFigure extends QueryNodeFigure {

	private static final Color NEGATED_COLOR_HEADER_BG = QueryUIPreferenceConstants.getNegatedHeaderBackgroundColor();

	private final Figure body = createBody();
	private final List<FieldConstraintFigure> fieldConstraintFigures = new ArrayList<>();
	private final Predicate<FieldConstraint> isFieldEditable;

	public QueryConstraintNodeFigure(final Constraint constraint, final Predicate<FieldConstraint> isFieldEditable) {
		super(constraint);
		this.isFieldEditable = isFieldEditable;
		add(body);
	}

	@Override
	public Constraint getElement() {
		return (Constraint) super.getElement();
	}

	@Override
	public void refresh() {
		super.refresh();
		final List<FieldConstraint> fieldConstraints = QueryModelHelper.getFieldConstraints(getElement());
		if (!fieldConstraints.equals(getShownFieldConstraints())) {
			createFieldConstraintFigures(fieldConstraints);
		}
		fieldConstraintFigures.forEach(figure -> figure.refresh(isFieldEditable.test(figure.getFieldConstraint())));
	}

	@Override
	public Color getBackgroundColor() {
		return getElement().isNegate() ? NEGATED_COLOR_HEADER_BG : super.getBackgroundColor();
	}

	@Override
	protected List<EditableValue> getEditableValues() {
		return fieldConstraintFigures.stream().filter(FieldConstraintFigure::isEnabled)
				.map(FieldConstraintFigure::getEditableValue).toList();
	}

	private List<FieldConstraint> getShownFieldConstraints() {
		return fieldConstraintFigures.stream().map(FieldConstraintFigure::getFieldConstraint).toList();
	}

	private void createFieldConstraintFigures(final List<FieldConstraint> fieldConstraints) {
		body.removeAll();
		fieldConstraintFigures.clear();
		for (final FieldConstraint fieldConstraint : fieldConstraints) {
			final FieldConstraintFigure figure = new FieldConstraintFigure(fieldConstraint, this::changeFeature);
			body.add(figure);
			fieldConstraintFigures.add(figure);
		}
	}
}
