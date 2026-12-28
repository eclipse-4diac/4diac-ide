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
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.eclipse.fordiac.ide.library.internal.LibraryFolders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Checks the comparison of library folders that a library replaces. */
@SuppressWarnings("static-method")
class LibraryFoldersTest {

	private Path root;

	@BeforeEach
	void createRoot() throws IOException {
		root = Files.createTempDirectory("libraryfolders"); //$NON-NLS-1$
	}

	@AfterEach
	void deleteRoot() throws IOException {
		try (var tree = Files.walk(root)) {
			for (final Path path : tree.sorted((a, b) -> b.compareTo(a)).toList()) {
				Files.delete(path);
			}
		}
	}

	@Test
	void equalPathsAreTheSameFolder() throws IOException {
		final Path folder = root.resolve("test01-1.0.0"); //$NON-NLS-1$

		assertTrue(LibraryFolders.isSameFolder(folder, root.resolve("test01-1.0.0"))); //$NON-NLS-1$
	}

	@Test
	void aFolderAndItsSpellingWithAnotherCaseAreTheSameFolderOnACaseInsensitiveFileSystem() throws IOException {
		final Path folder = Files.createDirectory(root.resolve("test01-1.0.0")); //$NON-NLS-1$
		final Path upperCase = root.resolve(folder.getFileName().toString().toUpperCase(Locale.ROOT));
		// macOS by default and Windows do not tell the folders apart, Linux does
		assumeTrue(Files.exists(upperCase), "the file system is case-sensitive"); //$NON-NLS-1$

		assertTrue(LibraryFolders.isSameFolder(folder, upperCase));
		assertTrue(LibraryFolders.isSameFolder(upperCase, folder));
	}

	@Test
	void aFolderAndAnotherPathOfItWithTheSameNameAreTheSameFolder() throws IOException {
		final Path folder = Files.createDirectories(root.resolve("a").resolve("test01-1.0.0")); //$NON-NLS-1$ //$NON-NLS-2$
		final Path detour = root.resolve("a").resolve("..").resolve("a").resolve("test01-1.0.0"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertNotEquals(folder, detour);

		assertTrue(LibraryFolders.isSameFolder(folder, detour));
	}

	@Test
	void foldersWithDifferentNamesAreDifferentFolders() throws IOException {
		final Path first = Files.createDirectory(root.resolve("test01-1.0.0")); //$NON-NLS-1$
		final Path second = Files.createDirectory(root.resolve("test01-1.1.0")); //$NON-NLS-1$

		assertFalse(LibraryFolders.isSameFolder(first, second));
	}

	@Test
	void foldersWithTheSameNameInDifferentPlacesAreDifferentFolders() throws IOException {
		final Path first = Files.createDirectories(root.resolve("a").resolve("test01-1.0.0")); //$NON-NLS-1$ //$NON-NLS-2$
		final Path second = Files.createDirectories(root.resolve("b").resolve("test01-1.0.0")); //$NON-NLS-1$ //$NON-NLS-2$

		assertFalse(LibraryFolders.isSameFolder(first, second));
	}

	@Test
	void aFolderThatDoesNotExistIsNotTheSameFolder() throws IOException {
		final Path installed = Files.createDirectories(root.resolve("a").resolve("test01-1.0.0")); //$NON-NLS-1$ //$NON-NLS-2$
		final Path missing = root.resolve("b").resolve("test01-1.0.0"); //$NON-NLS-1$ //$NON-NLS-2$

		assertFalse(LibraryFolders.isSameFolder(installed, missing));
	}
}
