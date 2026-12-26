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
 *   Mario Kastner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.model;

import java.text.MessageFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

public final class SymbolicNameValidator {

	/*
	 * Conform with specified pattern in library.xsd
	 */

	private static final Pattern LEADING_LETTER_PATTERN = Pattern.compile("[a-zA-Z]"); //$NON-NLS-1$
	private static final Pattern INVALID_CHARACTER_PATTERN = Pattern.compile("[^-_a-zA-Z0-9]"); //$NON-NLS-1$

	public static boolean validateSymbolicName(final String symbolicName, final int code, final EObject element,
			final EStructuralFeature feature, final DiagnosticChain diagnostics) {

		final Optional<String> errorMessage = validateSymbolicName(symbolicName);

		if (errorMessage.isEmpty()) {
			return true;
		}

		if (diagnostics != null) {
			final Diagnostic diagnostic = LibraryDiagnostic.error(errorMessage.get(), code, element, feature,
					symbolicName);
			diagnostics.add(diagnostic);
		}

		return false;
	}

	public static Optional<String> validateSymbolicName(final String symbolicName) {
		if (symbolicName == null || symbolicName.isBlank()) {
			return Optional.of(Messages.SymbolicNameVerifier_EmptyName);
		}

		if (!LEADING_LETTER_PATTERN.matcher(symbolicName).lookingAt()) {
			return Optional.of(MessageFormat.format(Messages.SymbolicNameVerifier_InvalidStart, symbolicName));
		}

		final var matcher = INVALID_CHARACTER_PATTERN.matcher(symbolicName);
		if (matcher.find()) {
			return Optional.of(MessageFormat.format(Messages.SymbolicNameVerifier_InvalidCharacter, symbolicName,
					matcher.group()));
		}

		return Optional.empty();
	}

	private SymbolicNameValidator() {
		throw new UnsupportedOperationException();
	}
}
