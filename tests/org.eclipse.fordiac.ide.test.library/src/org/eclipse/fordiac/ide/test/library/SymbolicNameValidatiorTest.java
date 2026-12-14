/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH and others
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
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.eclipse.fordiac.ide.library.model.SymbolicNameValidator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class SymbolicNameValidatiorTest {

	@SuppressWarnings("static-method")
	@ParameterizedTest
	@MethodSource("validNames")
	void testValidNames(final String name) {
		assertTrue(SymbolicNameValidator.validateSymbolicName(name).isEmpty());
	}

	@SuppressWarnings("static-method")
	@ParameterizedTest
	@MethodSource("invalidNames")
	void testInvalidNames(final String name) {
		assertTrue(SymbolicNameValidator.validateSymbolicName(name).isPresent());
	}

	@SuppressWarnings("nls")
	static Stream<String> validNames() {
		// @formatter:off
		return Stream.of("library",
				"MyLibrary",
				"a",
				"Z",
				"library123",
				"a0",
				"my_library",
				"my-library",
				"my__library",
				"my--library",
				"my_-library",
				"my-_library",
				"library_",
				"library-",
				"library__",
				"library--",
				"a_",
				"a-",
				"a__--__",
				"my-library_123",
				"IF",
				"BOOL");
		// @formatter:on
	}

	@SuppressWarnings("nls")
	static Stream<String> invalidNames() {
		// @formatter:off
		return Stream.of(
				// Missing or empty/blank symbolic name
				null,
				"",
				" ",

				// Starts with a digit
				"123",
				"123library",

				// Starts with an underscore or hyphen
				"_library",
				"-library",
				"__library",
				"--library",
				"_",
				"-",

				// Contains invalid special characters
				"my.library",
				"my::library",
				"my/library",
				"my\\library",
				"my@library",
				"my+library",
				"my*library",
				"my#library",
				"my$library",
				"my(library)",
				"my[library]",
				"my,library",
				"my;library",

				// Contains non-ASCII characters
				"librÄry",
				"Älibrary",

				// Contains whitespace characters
				"my library",
				" library",
				"library ",
				"my\tlibrary",
				"my\nlibrary");
		// @formatter:on
	}
}
