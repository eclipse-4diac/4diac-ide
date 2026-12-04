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
 *   Michael Oberlehner - add AllTypes and AllInstances
 *******************************************************************************/
package org.eclipse.fordiac.ide.bulkeditor.search;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.fordiac.ide.bulkeditor.editors.BulkEditorMode;
import org.eclipse.fordiac.ide.bulkeditor.query.QueryModelHelper;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AttributeConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AttributeDeclaration;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Connection;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Constraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FieldConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Instance;
import org.eclipse.fordiac.ide.bulkeditor.query.model.NetworkElement;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Occurrence;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PIN;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PinTarget;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Place;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Placeholder;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PropertyConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Query;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Type;
import org.eclipse.fordiac.ide.bulkeditor.search.PlaceConfig.ConnectionConfig;
import org.eclipse.fordiac.ide.bulkeditor.search.PlaceConfig.InstanceConfig;
import org.eclipse.fordiac.ide.bulkeditor.search.PlaceConfig.OccurrenceConfig;
import org.eclipse.fordiac.ide.bulkeditor.search.PlaceConfig.OccurrencesConfig;
import org.eclipse.fordiac.ide.bulkeditor.search.PlaceConfig.PinConfig;
import org.eclipse.fordiac.ide.bulkeditor.search.PlaceConfig.TypeConfig;
import org.eclipse.fordiac.ide.model.edit.helper.InitialValueHelper;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.libraryElement.Attribute;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.search.types.IEC61499SearchFilter;
import org.eclipse.fordiac.ide.model.typelibrary.AttributeTypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;

public final class QuerySearchAdapter {

	/** Placeholder reference syntax inside FieldConstraint values: ${key} */
	private static final Pattern PLACEHOLDER_REF = Pattern.compile("\\$\\{([^}]+)\\}"); //$NON-NLS-1$

	private final Query query;
	private final TypeLibrary typeLibrary;
	private final Map<String, String> placeholders;

	public QuerySearchAdapter(final Query query, final TypeLibrary typeLibrary) {
		this.query = query;
		this.typeLibrary = typeLibrary;
		this.placeholders = resolvePlaceholders(query);
	}

	public static Map<String, String> resolvePlaceholders(final Query query) {
		final Map<String, String> result = new HashMap<>();
		for (final Placeholder placeholder : query.getPlaceholder()) {
			final String key = placeholder.getKey();
			final String val = placeholder.getVal();
			if (key != null && !key.isBlank()) {
				result.put(key, val != null ? val : ""); //$NON-NLS-1$
			}
		}
		return result;
	}

	public static String substitutePlaceholders(final String value, final Map<String, String> placeholders) {
		if (value == null || placeholders.isEmpty() || value.indexOf('$') < 0) {
			return value;
		}
		final Matcher matcher = PLACEHOLDER_REF.matcher(value);
		final StringBuilder sb = new StringBuilder();
		while (matcher.find()) {
			final String replacement = placeholders.get(matcher.group(1));
			matcher.appendReplacement(sb,
					Matcher.quoteReplacement(replacement != null ? replacement : matcher.group()));
		}
		matcher.appendTail(sb);
		return sb.toString();
	}

	public static BulkEditorMode resolveTargetMode(final Query query) {
		return switch (query.getTarget().getTarget()) {
		case final AttributeDeclaration _ -> BulkEditorMode.SIMPLE_ATTRIBUTE;
		case final org.eclipse.fordiac.ide.bulkeditor.query.model.Attribute _ -> BulkEditorMode.ADVANCED_ATTRIBUTE;
		case null, default -> BulkEditorMode.VARIABLE;
		};
	}

	public AttributeTypeEntry resolveAttributeDeclarationType() {
		if (!(query.getTarget().getTarget() instanceof final AttributeDeclaration declaration)) {
			return null;
		}
		final String name = substitutePlaceholders(declaration.getName(), placeholders);
		return name == null || name.isBlank() ? null : typeLibrary.getAttributeTypeEntry(name);
	}

	public IEC61499SearchFilter buildTargetSearchFilter() {
		return switch (query.getTarget().getTarget()) {
		case final PinTarget pinTarget ->
			buildDefaultFilter(pinTarget.getConstraint(), BulkEditorMode.VARIABLE);
		case final org.eclipse.fordiac.ide.bulkeditor.query.model.Attribute attribute ->
			buildDefaultFilter(attribute.getConstraint(), BulkEditorMode.ADVANCED_ATTRIBUTE);
		case final AttributeDeclaration declaration -> buildAttributeDeclarationFilter(declaration);
		case null, default -> _ -> false;
		};
	}

	private IEC61499SearchFilter buildDefaultFilter(final Constraint constraint, final BulkEditorMode mode) {
		final FilterRecord filter = readConstraintTree(constraint);

		return searchCandidate -> switch (searchCandidate) {
		case final Attribute attribute when mode == BulkEditorMode.ADVANCED_ATTRIBUTE ->
			filter.accepts(MatchTarget.ofAttribute(attribute));
		case final VarDeclaration varDecl when mode == BulkEditorMode.VARIABLE ->
			filter.accepts(MatchTarget.of(varDecl.getName(), varDecl.getTypeName(), varDecl.getComment(),
					InitialValueHelper.getInitialOrDefaultValue(varDecl), varDecl));
		case null, default -> false;
		};
	}

	private IEC61499SearchFilter buildAttributeDeclarationFilter(final AttributeDeclaration declaration) {
		final String declName = substitutePlaceholders(declaration.getName(), placeholders);

		if (declName == null || declName.isBlank()) {
			return _ -> false;
		}

		return searchCandidate -> (searchCandidate instanceof final Attribute attribute
				&& attribute.getAttributeDeclaration() != null
				&& declName.equalsIgnoreCase(PackageNameHelper.getFullTypeName(attribute.getAttributeDeclaration())));
	}

	public PlaceConfig buildPlaceConfig() {
		final Place place = query.getPlace();
		// in attribute mode traverse pins only with pin node
		final boolean pinsImplicit = QueryModelHelper.isPinTargetQuery(query);

		//@formatter:off
		return new PlaceConfig(
		        buildTypeConfig(place.getAllTypes(), pinsImplicit),
		        buildTypeConfig(place.getSimpleType(), pinsImplicit),
		        buildTypeConfig(place.getBasicType(), pinsImplicit),
		        buildTypeConfig(place.getCompositeType(), pinsImplicit),
		        buildTypeConfig(place.getServiceInterfaceType(), pinsImplicit),
		        buildTypeConfig(place.getFunctionType(), pinsImplicit),
		        buildTypeConfig(place.getSubappType(), pinsImplicit),
		        buildTypeConfig(place.getStructType(), pinsImplicit),
		        buildTypeConfig(place.getAttributeType(), pinsImplicit),
		        buildInstanceConfig(place.getAllInstances(), pinsImplicit),
		        buildInstanceConfig(place.getSimpleFB(), pinsImplicit),
		        buildInstanceConfig(place.getBasicFB(), pinsImplicit),
		        buildInstanceConfig(place.getCompositeFB(), pinsImplicit),
		        buildInstanceConfig(place.getServiceInterfaceFB(), pinsImplicit),
		        buildInstanceConfig(place.getFunctionFB(), pinsImplicit),
		        buildInstanceConfig(place.getTypedSubapp(), pinsImplicit),
		        buildInstanceConfig(place.getUntypedSubapp(), pinsImplicit),
		        buildConnectionConfig(place.getConnection()),
		        place.isIgnoreLinkedLibraries(),
		        place.isSubappHierarchy(),
		        List.copyOf(place.getSubappHierarchyElements()));
		//@formatter:on
	}

	private TypeConfig buildTypeConfig(final Type type, final boolean pinsImplicit) {
		if (type == null) {
			return TypeConfig.INACTIVE;
		}
		return new TypeConfig(true, readConstraintTree(type.getConstraint()), buildPinConfig(type.getPin(), pinsImplicit));
	}

	private InstanceConfig buildInstanceConfig(final Instance instance, final boolean pinsImplicit) {
		if (instance == null) {
			return InstanceConfig.INACTIVE;
		}
		return new InstanceConfig(true, readConstraintTree(instance.getConstraint()),
				readOccurrencesConfig(instance), buildPinConfig(instance.getPin(), pinsImplicit));
	}

	private ConnectionConfig buildConnectionConfig(final Connection connection) {
		if (connection == null) {
			return ConnectionConfig.INACTIVE;
		}
		return new ConnectionConfig(true, readConstraintTree(connection.getConstraint()),
				readOccurrencesConfig(connection));
	}

	private PinConfig buildPinConfig(final PIN pin, final boolean pinsImplicit) {
		if (pin == null) {
			return pinsImplicit ? PinConfig.ACTIVE_UNFILTERED : PinConfig.INACTIVE;
		}
		return new PinConfig(true, readConstraintTree(pin.getConstraint()));
	}

	private FilterRecord readConstraintTree(final Constraint constraint) {
		if (constraint == null) {
			return FilterRecord.INACTIVE;
		}
		final AttributeTypeEntry declaration = constraint instanceof final PropertyConstraint property
				? QueryModelHelper.getExactAttributeDeclaration(property, typeLibrary, placeholders) : null;
		return new FilterRecord(true, constraint.isNegate(), constraint instanceof AttributeConstraint, declaration,
				readConstraintField(constraint, PropertyConstraint::getName),
				declaration == null ? readConstraintField(constraint, PropertyConstraint::getType) : MatcherConfig.INACTIVE,
				readConstraintField(constraint, PropertyConstraint::getComment),
				readConstraintField(constraint, PropertyConstraint::getValue),
				readSubConstraint(constraint.getOrConstraint()),
				readSubConstraint(constraint.getAndConstraint()));
	}

	private FilterRecord readSubConstraint(final Constraint constraint) {
		return constraint != null ? readConstraintTree(constraint) : null;
	}

	private OccurrencesConfig readOccurrencesConfig(final NetworkElement networkElement) {
		return new OccurrencesConfig(readOccurrenceConfig(networkElement.getApplicationOccurrence()),
				readOccurrenceConfig(networkElement.getCompositeFBOccurrence()),
				readOccurrenceConfig(networkElement.getTypedSubappOccurrence()));
	}

	private OccurrenceConfig readOccurrenceConfig(final Occurrence occurrence) {
		if (occurrence == null) {
			return OccurrenceConfig.INACTIVE;
		}
		return new OccurrenceConfig(true, readConstraintTree(occurrence.getConstraint()));
	}

	private MatcherConfig readConstraintField(final Constraint constraint,
			final Function<PropertyConstraint, FieldConstraint> field) {
		// only property constraints have field constraints
		if (constraint instanceof final PropertyConstraint propertyConstraint
				&& field.apply(propertyConstraint) instanceof final FieldConstraint fieldConstraint) {
			return new MatcherConfig(true, substitutePlaceholders(fieldConstraint.getValue(), placeholders),
					fieldConstraint.isCaseSensitive(), fieldConstraint.isWholeWord(), fieldConstraint.isEntire(),
					fieldConstraint.isRegex());
		}
		return MatcherConfig.INACTIVE;
	}
}
