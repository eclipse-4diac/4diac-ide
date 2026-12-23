/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class LibraryTestFixturesTest {

	@Test
	@SuppressWarnings("nls")
	void testCreateLibraryLeavesNoTemporaryFilesIfTheArchiveCannotBeWritten() throws IOException {
		final String name = "fail" + UUID.randomUUID();

		// a requirement without a version range fails after the archive was started
		final StringIndexOutOfBoundsException partial = assertThrows(StringIndexOutOfBoundsException.class,
				() -> LibraryTestFixtures.createLibrary(name, "1.0.0", "test01"));
		assertEquals(0, partial.getSuppressed().length);
		try (DirectoryStream<Path> folders = Files.newDirectoryStream(Path.of(System.getProperty("java.io.tmpdir")),
				"library*")) {
			for (final Path folder : folders) {
				assertFalse(Files.exists(folder.resolve(name + "-1.0.0.zip")), folder::toString);
			}
		}

		// a name with a folder that does not exist fails before the archive is created
		final NoSuchFileException missing = assertThrows(NoSuchFileException.class,
				() -> LibraryTestFixtures.createLibrary(name + "/x", "1.0.0"));
		assertEquals(0, missing.getSuppressed().length);
		final Path archive = Path.of(missing.getFile());
		assertEquals("x-1.0.0.zip", archive.getFileName().toString());
		assertFalse(Files.exists(archive.getParent().getParent()), "temporary folder left behind");
	}
}
