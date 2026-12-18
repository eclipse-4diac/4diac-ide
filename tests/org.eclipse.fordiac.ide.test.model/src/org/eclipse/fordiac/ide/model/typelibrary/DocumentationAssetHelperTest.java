/*******************************************************************************
 * Copyright (c) 2026 Dev
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Dev - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.model.typelibrary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;

import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings({ "nls", "static-method" })
class DocumentationAssetHelperTest {

	private IProject project;

	@BeforeEach
	void setUp() throws CoreException {
		project = ResourcesPlugin.getWorkspace().getRoot().getProject("DocumentationAssetHelperTest");
		project.create(null);
		project.open(null);
	}

	@AfterEach
	void tearDown() throws CoreException {
		project.delete(true, true, null);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void resolvesAssetsUsingFileSystemCaseRules(final boolean hidden) throws CoreException {
		final IFolder existing = project.getFolder(".Pump.SUB.assets");
		existing.create(false, true, null);
		existing.setHidden(hidden);
		final var document = existing.getFile("type.adoc");
		document.create(new ByteArrayInputStream(new byte[0]), false, null);
		final IFolder expected = project.getFolder(".Pump.sub.assets");

		final IFolder result = DocumentationAssetHelper.getDocumentationAssetFolder(project.getFile("Pump.sub"));
		final boolean sameDirectory = Files.isDirectory(expected.getLocation().toPath());
		assertEquals(sameDirectory ? existing : expected, result);
		assertEquals(sameDirectory, result.getFile("type.adoc").exists());
	}

	@Test
	void returnsExpectedFolderForNewDocumentation() {
		final IFolder result = DocumentationAssetHelper.getDocumentationAssetFolder(project.getFile("Pump.sub"));
		assertEquals(project.getFolder(".Pump.sub.assets"), result);
		assertFalse(result.exists());
	}
}
