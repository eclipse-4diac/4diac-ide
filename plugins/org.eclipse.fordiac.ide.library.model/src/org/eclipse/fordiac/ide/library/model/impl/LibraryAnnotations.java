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
package org.eclipse.fordiac.ide.library.model.impl;

import java.util.Map;

import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.fordiac.ide.library.model.SymbolicNameValidator;
import org.eclipse.fordiac.ide.library.model.library.Library;
import org.eclipse.fordiac.ide.library.model.library.LibraryPackage;
import org.eclipse.fordiac.ide.library.model.library.util.LibraryValidator;

public final class LibraryAnnotations {

	public static boolean validateSymbolicName(final Library library, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		return SymbolicNameValidator.validateSymbolicName(library.getSymbolicName(),
				LibraryValidator.LIBRARY__VALIDATE_SYMBOLIC_NAME, library,
				LibraryPackage.Literals.LIBRARY__SYMBOLIC_NAME, diagnostics);
	}

	private LibraryAnnotations() {
		/* This utility class should not be instantiated */
	}

}
