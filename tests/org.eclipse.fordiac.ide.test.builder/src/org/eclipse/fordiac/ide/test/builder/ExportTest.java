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
package org.eclipse.fordiac.ide.test.builder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Path;
import org.eclipse.fordiac.ide.export.ExportException;
import org.eclipse.fordiac.ide.export.forte_ng.ForteNgExportFilter;
import org.eclipse.fordiac.ide.test.model.FordiacProjectLoader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.osgi.framework.FrameworkUtil;

/**
 * Exports types from a built workspace project, where the references in
 * initial values are resolved using the workspace index.
 */
@SuppressWarnings({ "nls", "static-method" })
class ExportTest {

	private static final String PROJECT_PATH = "data/ExportTest";
	private static final String TYPE_LIBRARY_FOLDER_NAME = "Type Library";

	private static IProject project;

	@BeforeAll
	static void setUpBeforeClass() throws CoreException, IOException {
		project = new FordiacProjectLoader(FrameworkUtil.getBundle(ExportTest.class), new Path(PROJECT_PATH))
				.getEclipseProject();
		ResourcesPlugin.getWorkspace().build(IncrementalProjectBuilder.FULL_BUILD, null);
	}

	@Test
	void testStructInitializer() throws ExportException, IOException {
		assertContains("var_Step2(forte::CIEC_StructInitInner(22.0_REAL, 3_INT))", exportStruct("StructInitMiddle"));
	}

	@Test
	void testNestedStructInitializer() throws ExportException, IOException {
		assertContains(
				"var_Profile(forte::CIEC_StructInitMiddle(5.0_REAL, forte::CIEC_StructInitInner(44.0_REAL, 3_INT), "
						+ "forte::CIEC_StructInitInner(22.0_REAL, 3_INT)))",
				exportStruct("StructInitOuter"));
	}

	private static String exportStruct(final String name) throws ExportException, IOException {
		final IFile file = project.getFolder(TYPE_LIBRARY_FOLDER_NAME).getFile(name + ".dtp");
		final java.nio.file.Path destination = Files.createTempDirectory("ExportTest");
		try {
			final ForteNgExportFilter filter = new ForteNgExportFilter();
			filter.export(file, destination.toString(), true);
			assertEquals(List.of(), filter.getErrors());
			return Files.readString(destination.resolve("src").resolve(name + "_dtp.cpp"));
		} finally {
			deleteTree(destination);
		}
	}

	private static void assertContains(final String expected, final String content) {
		assertTrue(content.contains(expected), () -> "Expected to find \"" + expected + "\" in:\n" + content);
	}

	private static void deleteTree(final java.nio.file.Path root) throws IOException {
		try (Stream<java.nio.file.Path> paths = Files.walk(root)) {
			for (final java.nio.file.Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
	}
}
