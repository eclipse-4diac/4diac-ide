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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryPermission;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.uao.UaoLibraryImporter;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.systemmanagement.ProjectCreator;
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
		removeInstallation(installation);
	}

	private static void removeInstallation(final Path installation) throws IOException {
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
		writeManifest("""
				<Sources>
					<Path>src</Path>
					<Path>extras/Listed.fbt</Path>
					<Path>typelib/motors/Drive.fbt</Path>
				</Sources>
				""", "");
		final Path src = Files.createDirectories(module.resolve("src/devices"));
		final String nativeType = "<DataType Name='Native'/>";
		Files.writeString(src.resolve("Native.DtP"), nativeType);
		final String listedType = "<FBType Name='Listed'/>";
		Files.writeString(Files.createDirectory(module.resolve("extras")).resolve("Listed.fbt"), listedType);
		final Path packaged = Files.createDirectories(module.resolve("typelib/motors"));
		Files.writeString(packaged.resolve("Drive.fbt"), "<FBType Name='Drive'/>");
		final String adapter = "<!-- <FBType Name='Example'/> " + " ".repeat(20_000)
				+ " -->\n<AdapterType Name='Port'/>";
		Files.writeString(src.resolve("type.xml"), adapter);

		assertNotNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));

		final var manifest = ManifestHelper.getFolderManifest(installation);
		assertNotNull(manifest);
		assertEquals(name, manifest.getProduct().getSymbolicName());
		final Path typelib = installation.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME);
		assertEquals(nativeType, Files.readString(typelib.resolve("devices/Native.DtP")));
		assertEquals(listedType, Files.readString(typelib.resolve("extras/Listed.fbt")));
		assertEquals(adapter, Files.readString(typelib.resolve("devices/Port.adp")));
		assertTrue(Files.isRegularFile(typelib.resolve("motors/Drive.fbt")));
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
		final Path installedType = installation.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME).resolve("Motor.fbt");
		final Path installedManifest = installation.resolve(LibraryManager.MANIFEST);
		final String originalManifest = Files.readString(installedManifest);

		Files.writeString(first, replacement);
		final Path duplicate = Files.writeString(src.resolve("second.xml"), replacement);
		assertNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));
		assertEquals(original, Files.readString(installedType));
		assertEquals(originalManifest, Files.readString(installedManifest));

		Files.delete(duplicate);
		writeManifest(module, name, "Version='1.0.0' DisplayName='Updated library'", "", "");
		assertEquals(originalUri, UaoLibraryImporter.convertAndInstall(module, null, false, false));
		assertEquals(replacement, Files.readString(installedType));
		final var records = LibraryManager.INSTANCE.getExtractedLibraries().get(name);
		assertNotNull(records);
		assertEquals(1, records.size());
		assertEquals("Updated library", records.getFirst().name());
	}

	@Test
	void rejectsUnsupportedDependencyNameBeforeInstallation() throws IOException {
		writeManifest("", "<Dependencies><Dependency Name='vendor.component' Version='1.0.0'/></Dependencies>");

		assertNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));
		assertFalse(Files.exists(installation));
	}

	@Test
	void rejectsMissingAndUnsupportedProductVersions() throws IOException {
		final Path fallback = installation.resolveSibling(name + "-0.0.0");
		try {
			for (final String attributes : List.of("", "Version='1.0.0.preview'")) {
				writeManifest(module, name, attributes, "", "");
				assertNull(UaoLibraryImporter.convertAndInstall(module, null, false, false));
				assertFalse(Files.exists(fallback));
			}
		} finally {
			removeInstallation(fallback);
		}
	}

	@Test
	void resolvesTransitiveDependencyWithoutAutoBuild() throws CoreException, IOException {
		final boolean wasAutoBuilding = LibraryTestFixtures.setAutoBuilding(false);
		final var root = ResourcesPlugin.getWorkspace().getRoot();
		final String dependencyName = name + "-dependency";
		final Path dependencyInstallation = installation.resolveSibling(dependencyName + "-1.0.0");
		try {
			final Path dependencyModule = Files.createDirectory(module.resolve("dependency"));
			writeManifest(dependencyModule, dependencyName, "Version='1.0.0'", "", "");
			assertNotNull(UaoLibraryImporter.convertAndInstall(dependencyModule, null, false, false));
			writeManifest("", "<Dependencies><Dependency Name='" + dependencyName
					+ "' Version='1.0.0'/></Dependencies>");
			final var project = ProjectCreator.of(name, root.getLocation().append(name))
					.create(new NullProgressMonitor());
			project.refreshLocal(IResource.DEPTH_INFINITE, null);
			assertNotNull(UaoLibraryImporter.convertAndInstall(module, project, true, true));
			final var dependency = project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(dependencyName);
			assertTrue(dependency.isLinked());
		} finally {
			try {
				LibraryTestFixtures.deleteProject(name);
				removeInstallation(dependencyInstallation);
			} finally {
				LibraryTestFixtures.setAutoBuilding(wasAutoBuilding);
			}
		}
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
		writeManifest(module, name, "Version='1.0.0'", sources, dependencies);
	}

	private static void writeManifest(final Path folder, final String name, final String libraryAttributes,
			final String sources, final String dependencies) throws IOException {
		Files.writeString(folder.resolve("MANIFEST.MF"), """
				<Manifest xmlns="http://tempuri.org/library-mgmt">
					<Library Name="%s" %s>%s</Library>
					%s
				</Manifest>
				""".formatted(name, libraryAttributes, sources, dependencies));
	}
}
