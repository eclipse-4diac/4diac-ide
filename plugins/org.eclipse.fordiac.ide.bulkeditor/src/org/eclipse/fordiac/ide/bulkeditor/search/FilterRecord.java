/*******************************************************************************
 * Copyright (c) 2025, 2026 Primetals Technologies Austria GmbH, Osoft e.U.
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
package org.eclipse.fordiac.ide.bulkeditor.search;

import java.util.regex.Pattern;

import org.eclipse.fordiac.ide.model.data.DirectlyDerivedType;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.typelibrary.AttributeTypeEntry;

public class FilterRecord {

	public static final FilterRecord INACTIVE = new FilterRecord(false, false, false, null, MatcherConfig.INACTIVE,
			MatcherConfig.INACTIVE, MatcherConfig.INACTIVE, MatcherConfig.INACTIVE, null, null);

	private final boolean selected;
	private final boolean negate;
	private final boolean attributeConstraint;
	private final AttributeTypeEntry declaration;
	private final MatcherConfig nameConfig;
	private final MatcherConfig typeConfig;
	private final MatcherConfig commentConfig;
	private final MatcherConfig valueConfig;
	private final Pattern namePattern;
	private final Pattern typePattern;
	private final Pattern commentPattern;
	private final Pattern valuePattern;
	private final FilterRecord orConstraint;
	private final FilterRecord andConstraint;

	public FilterRecord(final boolean selected, final boolean negate, final boolean attributeConstraint,
			final AttributeTypeEntry declaration, final MatcherConfig nameConfig, final MatcherConfig typeConfig,
			final MatcherConfig commentConfig, final MatcherConfig valueConfig, final FilterRecord orConstraint,
			final FilterRecord andConstraint) {
		this.selected = selected;
		this.negate = negate;
		this.attributeConstraint = attributeConstraint;
		this.declaration = declaration;
		this.nameConfig = nameConfig;
		this.typeConfig = typeConfig;
		this.commentConfig = commentConfig;
		this.valueConfig = valueConfig;
		this.namePattern = StringMatcher.createPattern(nameConfig);
		this.typePattern = StringMatcher.createPattern(typeConfig);
		this.commentPattern = StringMatcher.createPattern(commentConfig);
		this.valuePattern = StringMatcher.createPattern(valueConfig);

		this.orConstraint = orConstraint;
		this.andConstraint = andConstraint;
	}

	public boolean accepts(final MatchTarget target) {
		return !selected || matches(target);
	}

	private boolean matches(final MatchTarget element) {
		return (matchesConstraint(element) && (andConstraint == null || andConstraint.matches(element)))
				|| (orConstraint != null && orConstraint.matches(element));
	}

	private boolean matchesConstraint(final MatchTarget element) {
		if (attributeConstraint) {
			return element.attributes().stream().map(MatchTarget::ofAttribute).anyMatch(this::matchesFields) != negate;
		}
		return matchesFields(element) != negate;
	}

	private boolean matchesFields(final MatchTarget target) {
		return matchesName(target)
				&& matchesType(target)
				&& StringMatcher.matches(target.comment(), commentConfig, commentPattern)
				&& StringMatcher.matches(target.value(), valueConfig, valuePattern);
	}

	private boolean matchesName(final MatchTarget target) {
		if (declaration != null) {
			return target.declaration() != null && target.declaration().getTypeEntry() == declaration;
		}
		if (StringMatcher.matches(target.name(), nameConfig, namePattern)) {
			return true;
		}
		// A qualified proposal must also find attributes stored under an imported short name.
		return target.declaration() != null && nameConfig.value() != null
				&& nameConfig.value().contains(PackageNameHelper.PACKAGE_NAME_DELIMITER)
				&& StringMatcher.matches(PackageNameHelper.getFullTypeName(target.declaration()), nameConfig, namePattern);
	}

	private boolean matchesType(final MatchTarget target) {
		if (StringMatcher.matches(target.type(), typeConfig, typePattern)) {
			return true;
		}
		return target.declaration() != null
				&& target.declaration().getType() instanceof final DirectlyDerivedType derived
				&& derived.getBaseType() != null
				&& StringMatcher.matches(derived.getBaseType().getName(), typeConfig, typePattern);
	}
}
