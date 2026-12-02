/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryPermission;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.uao.UaoLibraryImporter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@SuppressWarnings("nls")
class UaoLibraryImportTest {

	@TempDir
	Path module;

	private final String name = "UaoTest-" + UUID.randomUUID();
	private final Path installation = ResourcesPlugin.getWorkspace().getRoot().getLocation().toPath()
			.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(name + "-1.0.0");

	@AfterEach
	void removeInstallation() throws IOException {
		if (!Files.exists(installation)) {
			return;
		}
		final List<Path> installedFiles;
		try (var paths = Files.walk(installation)) {
			installedFiles = paths.sorted(Comparator.reverseOrder()).toList();
		}
		for (final Path path : installedFiles) {
			LibraryPermission.setPathEditable(path);
			Files.delete(path);
		}
	}

	@Test
	void importsNativeSourcesAndUsesTheXmlRootForConvertedTypes() throws IOException {
		writeManifest("<Sources><Path>src</Path><Path>Listed.fbt</Path></Sources>", "");
		final Path src = Files.createDirectory(module.resolve("src"));
		final String nativeType = "<DataType Name='Native'/>";
		Files.writeString(src.resolve("Native.DtP"), nativeType);
		final String listedType = "<FBType Name='Listed'/>";
		Files.writeString(module.resolve("Listed.fbt"), listedType);
		final String adapter = """
				<!-- Old example: <FBType Name="Example"/> -->
				<AdapterType Name='Port'/>
				""";
		Files.writeString(src.resolve("type.xml"), adapter);

		assertNotNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));

		final var manifest = ManifestHelper.getFolderManifest(installation);
		assertNotNull(manifest);
		assertEquals(name, manifest.getProduct().getSymbolicName());
		final Path typelib = installation.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME);
		assertEquals(nativeType, Files.readString(typelib.resolve("src/Native.DtP")));
		assertEquals(listedType, Files.readString(typelib.resolve("Listed.fbt")));
		assertEquals(adapter, Files.readString(typelib.resolve("src/Port.adp")));
	}

	@Test
	void preservesInstalledLibraryWhenReplacementFailsAndAllowsRetry() throws IOException {
		writeManifest("", "");
		final Path src = Files.createDirectory(module.resolve("src"));
		final Path first = src.resolve("first.xml");
		final String original = "<FBType Name='Motor'/>";
		final String replacement = "<FBType Name='Motor' Comment='Updated'/>";
		Files.writeString(first, original);
		final var originalUri = UaoLibraryImporter.convertAndInstall(module, null, false, false);
		assertNotNull(originalUri);
		final Path installedType = installation.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME).resolve("src/Motor.fbt");
		final Path installedManifest = installation.resolve(LibraryManager.MANIFEST);
		final String originalManifest = Files.readString(installedManifest);

		Files.writeString(first, replacement);
		final Path duplicate = Files.writeString(src.resolve("second.xml"), replacement);
		assertNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));
		assertEquals(original, Files.readString(installedType));
		assertEquals(originalManifest, Files.readString(installedManifest));

		Files.delete(duplicate);
		assertEquals(originalUri, UaoLibraryImporter.convertAndInstall(module, null, false, false));
		assertEquals(replacement, Files.readString(installedType));
	}

	@Test
	void rejectsUnsupportedDependencyNameBeforeInstallation() throws IOException {
		writeManifest("", "<Dependencies><Dependency Name='vendor.component' Version='1.0.0'/></Dependencies>");

		assertNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));
		assertFalse(Files.exists(installation));
	}

	@Test
	void reportsFailureWhenTheProjectCannotImportLibraries() throws IOException, CoreException {
		writeManifest("", "");
		final var project = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
		project.create(null);
		try {
			project.open(null);
			assertNull(UaoLibraryImporter.convertAndInstall(module, project, true, false));
		} finally {
			project.delete(true, null);
		}
	}

	private void writeManifest(final String sources, final String dependencies) throws IOException {
		Files.writeString(module.resolve("MANIFEST.MF"), """
				<Manifest xmlns="http://tempuri.org/library-mgmt">
					<Library Name="%s" Version="1.0.0">%s</Library>
					%s
				</Manifest>
				""".formatted(name, sources, dependencies));
	}
}
