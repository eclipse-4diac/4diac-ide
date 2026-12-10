/*******************************************************************************
 * Copyright (c) 2026 Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.bulkeditor.query.figures;

import java.util.Objects;

import org.eclipse.draw2d.IFigure;
import org.eclipse.draw2d.Label;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.fordiac.ide.bulkeditor.Messages;
import org.eclipse.fordiac.ide.bulkeditor.query.QueryModelHelper;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AllInstances;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AllTypes;
import org.eclipse.fordiac.ide.bulkeditor.query.model.ApplicationOccurrence;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Attribute;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AttributeConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AttributeDeclaration;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AttributeType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.BasicFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.BasicType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.CompositeFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.CompositeFBOccurrence;
import org.eclipse.fordiac.ide.bulkeditor.query.model.CompositeType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Connection;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Constraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FieldConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FunctionFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FunctionType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PIN;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PinTarget;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Place;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Placeholder;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PropertyConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Query;
import org.eclipse.fordiac.ide.bulkeditor.query.model.QueryPackage;
import org.eclipse.fordiac.ide.bulkeditor.query.model.ServiceInterfaceFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.ServiceInterfaceType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.SimpleFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.SimpleType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.StructType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.SubappType;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Target;
import org.eclipse.fordiac.ide.bulkeditor.query.model.TypedSubapp;
import org.eclipse.fordiac.ide.bulkeditor.query.model.TypedSubappOccurrence;
import org.eclipse.fordiac.ide.bulkeditor.query.model.UntypedSubapp;
import org.eclipse.osgi.util.NLS;

/** Tooltips explaining the nodes and fields of the query viewer. */
final class QueryToolTips {

	/** Returns the tooltip of the header of the node showing the element, or null if there is none. */
	static String getNodeToolTip(final EObject element) {
		return switch (element) {
		case final Constraint constraint when constraint.isNegate() -> Messages.QueryToolTip_NegatedConstraint;
		case final AttributeConstraint _ -> Messages.QueryToolTip_AttributeConstraint;
		case final PropertyConstraint _ -> Messages.QueryToolTip_PropertyConstraint;
		case final Query _ -> Messages.QueryToolTip_Query;
		case final Placeholder _ -> Messages.QueryToolTip_Placeholder;
		case final Target _ -> Messages.QueryToolTip_Target;
		case final PinTarget _ -> Messages.QueryToolTip_PinTarget;
		case final Attribute _ -> Messages.QueryToolTip_Attribute;
		case final AttributeDeclaration _ -> Messages.QueryToolTip_AttributeDeclaration;
		case final Place _ -> Messages.QueryToolTip_Place;
		case final AllInstances _ -> instanceToolTip(Messages.QueryToolTip_AllInstances);
		case final SimpleFB _ -> instanceToolTip(Messages.QueryToolTip_SimpleFB);
		case final BasicFB _ -> instanceToolTip(Messages.QueryToolTip_BasicFB);
		case final CompositeFB _ -> instanceToolTip(Messages.QueryToolTip_CompositeFB);
		case final ServiceInterfaceFB _ -> instanceToolTip(Messages.QueryToolTip_ServiceInterfaceFB);
		case final FunctionFB _ -> instanceToolTip(Messages.QueryToolTip_FunctionFB);
		case final TypedSubapp _ -> instanceToolTip(Messages.QueryToolTip_TypedSubapp);
		case final UntypedSubapp _ -> Messages.QueryToolTip_UntypedSubapp; // untyped subapps have no type field
		case final Connection _ -> Messages.QueryToolTip_Connection;
		case final AllTypes _ -> typeToolTip(Messages.QueryToolTip_AllTypes);
		case final SimpleType _ -> typeToolTip(Messages.QueryToolTip_SimpleType);
		case final BasicType _ -> typeToolTip(Messages.QueryToolTip_BasicType);
		case final CompositeType _ -> typeToolTip(Messages.QueryToolTip_CompositeType);
		case final ServiceInterfaceType _ -> typeToolTip(Messages.QueryToolTip_ServiceInterfaceType);
		case final FunctionType _ -> typeToolTip(Messages.QueryToolTip_FunctionType);
		case final SubappType _ -> typeToolTip(Messages.QueryToolTip_SubappType);
		case final StructType _ -> typeToolTip(Messages.QueryToolTip_StructType);
		case final AttributeType _ -> typeToolTip(Messages.QueryToolTip_AttributeType);
		case final PIN _ -> Messages.QueryToolTip_Pin;
		case final ApplicationOccurrence _ -> Messages.QueryToolTip_ApplicationOccurrence;
		case final CompositeFBOccurrence _ -> Messages.QueryToolTip_CompositeFBOccurrence;
		case final TypedSubappOccurrence _ -> Messages.QueryToolTip_TypedSubappOccurrence;
		default -> null;
		};
	}

	/** Returns the tooltip of the value of a field constraint, or null if there is none. */
	static String getFieldToolTip(final FieldConstraint field, final boolean editable) {
		final EStructuralFeature feature = field.eContainmentFeature();
		if (feature == QueryPackage.Literals.PROPERTY_CONSTRAINT__NAME) {
			return QueryModelHelper.isAttributeNameField(field) ? Messages.QueryToolTip_AttributeNameField
					: Messages.QueryToolTip_NameField;
		}
		if (feature == QueryPackage.Literals.PROPERTY_CONSTRAINT__TYPE) {
			// the type is locked when the name selects an attribute declaration
			return editable ? Messages.QueryToolTip_TypeField : Messages.QueryToolTip_LockedTypeField;
		}
		if (feature == QueryPackage.Literals.PROPERTY_CONSTRAINT__COMMENT) {
			return Messages.QueryToolTip_CommentField;
		}
		if (feature == QueryPackage.Literals.PROPERTY_CONSTRAINT__VALUE) {
			return Messages.QueryToolTip_ValueField;
		}
		return null;
	}

	/** Shows the text as tooltip of the figure, the tooltip is only replaced when the text changes. */
	static void setToolTip(final IFigure figure, final String text) {
		final String current = figure.getToolTip() instanceof final Label label ? label.getText() : null;
		if (!Objects.equals(current, text)) {
			figure.setToolTip(text != null ? new Label(text) : null);
		}
	}

	private static String instanceToolTip(final String instanceKind) {
		return NLS.bind(Messages.QueryToolTip_Instance, instanceKind);
	}

	private static String typeToolTip(final String typeKind) {
		return NLS.bind(Messages.QueryToolTip_Type, typeKind);
	}

	private QueryToolTips() {
		// utility class
	}
}
