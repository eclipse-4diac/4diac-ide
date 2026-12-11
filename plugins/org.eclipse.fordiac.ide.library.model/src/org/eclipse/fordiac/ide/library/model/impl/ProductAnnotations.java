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
import org.eclipse.fordiac.ide.library.model.library.LibraryPackage;
import org.eclipse.fordiac.ide.library.model.library.Product;
import org.eclipse.fordiac.ide.library.model.library.util.LibraryValidator;

public final class ProductAnnotations {

	public static boolean validateSymbolicName(final Product product, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		final String symbolicName = product.getSymbolicName();
		// Symbolic name is optional for product
		return symbolicName == null || SymbolicNameValidator.validateSymbolicName(symbolicName,
				LibraryValidator.PRODUCT__VALIDATE_SYMBOLIC_NAME, product,
				LibraryPackage.Literals.PRODUCT__SYMBOLIC_NAME, diagnostics);
	}

	private ProductAnnotations() {
		/* This utility class should not be instantiated */
	}

}
