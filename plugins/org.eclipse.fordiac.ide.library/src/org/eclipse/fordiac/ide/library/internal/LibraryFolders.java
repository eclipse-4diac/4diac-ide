/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Anthropic Claude.
 * The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Tells whether two paths name the same library folder.
 */
public final class LibraryFolders {

	private LibraryFolders() {
		throw new UnsupportedOperationException("Utility class should not be instantiated!"); //$NON-NLS-1$
	}

	/**
	 * Checks whether two paths are the same library folder. {@link Path#equals}
	 * compares the names, so it is case-sensitive on macOS, where the file system
	 * is not by default: {@code TEST01-1.0.0} and {@code test01-1.0.0} are then
	 * different paths of the same folder. Paths with the same name, apart from the
	 * case, are therefore compared by the folder they refer to, if both exist.
	 *
	 * @param first  a path
	 * @param second another path
	 * @return {@code true}, if both paths are equal, or have the same name apart
	 *         from the case and refer to the same existing folder
	 * @throws IOException if the folders cannot be compared
	 */
	public static boolean isSameFolder(final Path first, final Path second) throws IOException {
		if (first.equals(second)) {
			return true;
		}
		final Path firstName = first.getFileName();
		final Path secondName = second.getFileName();
		if (firstName == null || secondName == null || !firstName.toString().equalsIgnoreCase(secondName.toString())) {
			return false;
		}
		try {
			return Files.isSameFile(first, second);
		} catch (final NoSuchFileException e) {
			return false; // a folder that does not exist is not a folder of an installed library
		}
	}
}
