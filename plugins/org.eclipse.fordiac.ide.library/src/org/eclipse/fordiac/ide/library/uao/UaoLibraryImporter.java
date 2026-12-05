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
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.uao;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.MessageFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.URIUtil;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryPermission;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.model.LibraryElementTags;
import org.tempuri.library.mgmt.LibraryType;
import org.tempuri.library.mgmt.ManifestType;

public final class UaoLibraryImporter {

	private static final Map<String, String> XML_TYPE_ENDINGS = Map.of(
			LibraryElementTags.FB_TYPE, "fbt", LibraryElementTags.ADAPTER_TYPE, "adp", //$NON-NLS-1$ //$NON-NLS-2$
			LibraryElementTags.SUBAPPTYPE_ELEMENT, "sub", LibraryElementTags.DATA_TYPE, "dtp", //$NON-NLS-1$ //$NON-NLS-2$
			LibraryElementTags.RESOURCETYPE_ELEMENT, "res", LibraryElementTags.DEVICETYPE_ELEMENT, "dev", //$NON-NLS-1$ //$NON-NLS-2$
			LibraryElementTags.SEGMENT_TYPE_ELEMENT, "seg", LibraryElementTags.SYSTEM, "sys"); //$NON-NLS-1$ //$NON-NLS-2$

	private static final java.net.URI WORKSPACE_LIB_URI = java.net.URI
			.create("WORKSPACE_LOC/" + LibraryManager.EXTRACTED_LIB_DIRECTORY); //$NON-NLS-1$

	private UaoLibraryImporter() {
		// util
	}

	public static java.net.URI convertAndInstall(final Path uaoFolder, final IProject project, final boolean autoImport,
			final boolean resolve) {

		final ManifestType uaoManifest = UaoEmfManifestLoader.loadManifestType(uaoFolder).orElse(null);
		if (uaoManifest == null || uaoManifest.getLibrary() == null) {
			ILog.get().warn(
					MessageFormat.format("UAO Manifest.mf could not be loaded as EMF model from {0}", uaoFolder)); //$NON-NLS-1$
			return null;
		}

		try {
			final Manifest manifest = UaoTo4diacManifestConverter.convert(uaoManifest);
			final var product = manifest.getProduct();
			final String folderName = product.getSymbolicName() + "-" + product.getVersionInfo().getVersion(); //$NON-NLS-1$
			final Path workspaceRoot = ResourcesPlugin.getWorkspace().getRoot().getLocation().toPath();
			final Path destination = workspaceRoot.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(folderName);
			Files.createDirectories(destination.getParent());
			install(uaoFolder, uaoManifest.getLibrary(), manifest, destination);

			final java.net.URI importUri = URIUtil.append(WORKSPACE_LIB_URI, folderName);
			final LibraryManager manager = LibraryManager.INSTANCE;
			manager.refreshLibrary(destination);
			if (autoImport && project != null) {
				if (!manager.importLibrary(project, importUri, true, false)) {
					ILog.get().warn("Could not import " + folderName + " into project " + project.getName()); //$NON-NLS-1$ //$NON-NLS-2$
					return null;
				}
				if (resolve) {
					project.getFile(LibraryManager.MANIFEST).refreshLocal(IResource.DEPTH_ZERO, null);
					final Manifest projectManifest = ManifestHelper.getContainerManifest(project);
					if (projectManifest == null) {
						throw new IOException("Could not read the manifest for project " + project.getName()); //$NON-NLS-1$
					}
					manager.resolveDependencies(project, projectManifest, null);
				}
			}
			return importUri;
		} catch (final CoreException | IOException | RuntimeException e) {
			ILog.get().error("Cannot import UAO library from " + uaoFolder, e); //$NON-NLS-1$
			return null;
		}
	}

	private static void install(final Path source, final LibraryType library, final Manifest manifest,
			final Path destination) throws IOException {
		final Path work = Files.createTempDirectory(destination.getParent(), ".uao-"); //$NON-NLS-1$
		final Path staged = work.resolve("new"); //$NON-NLS-1$
		final Path backup = work.resolve("previous"); //$NON-NLS-1$
		boolean installed = false;
		try {
			final Path typelib = Files.createDirectories(staged.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME));
			copyAndConvertSources(source, library, typelib);
			write4diacManifest(staged.resolve(LibraryManager.MANIFEST), manifest);
			replaceInstallation(staged, destination, backup);
			installed = true;
		} finally {
			try {
				deleteFolderIfExists(staged);
				if (installed) {
					deleteFolderIfExists(backup);
				}
				// If rollback failed, keep the previous installation for recovery.
				Files.delete(work);
			} catch (final IOException e) {
				ILog.get().warn("Could not clean up UAO import directory " + work, e); //$NON-NLS-1$
			}
		}
	}

	private static synchronized void replaceInstallation(final Path staged, final Path destination, final Path backup)
			throws IOException {
		if (Files.notExists(destination, LinkOption.NOFOLLOW_LINKS)) {
			Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE);
			return;
		}
		Files.move(destination, backup, StandardCopyOption.ATOMIC_MOVE);
		try {
			Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE);
		} catch (final IOException e) {
			try {
				Files.move(backup, destination, StandardCopyOption.ATOMIC_MOVE);
			} catch (final IOException rollbackFailure) {
				e.addSuppressed(rollbackFailure);
			}
			throw e;
		}
	}

	private static void write4diacManifest(final Path manifestPath, final Manifest m) throws IOException {
		final URI emfUri = URI.createURI(manifestPath.toUri().toString());
		final Resource res = ManifestHelper.createResource(emfUri);
		res.getContents().add(m);
		res.save(Map.of());

		LibraryPermission.setPathReadOnly(manifestPath);
	}

	private static void copyAndConvertSources(final Path uaoFolder, final LibraryType lib, final Path destTypelib)
			throws IOException {

		// Prefer explicit <Sources><Path>..</Path></Sources>, else default to "src"
		final List<String> sourcePaths = (lib.getSources() != null && lib.getSources().getPath() != null
				&& !lib.getSources().getPath().isEmpty()) ? lib.getSources().getPath() : List.of("src"); //$NON-NLS-1$

		final Path sourceRoot = uaoFolder.toRealPath();
		final Map<Path, Path> sourceFiles = new LinkedHashMap<>();
		for (final String sourcePath : sourcePaths) {
			final String relative = normalizeRelPathOrNull(sourcePath);
			if (relative != null) {
				collectTypeCandidates(sourceRoot, sourceRoot.resolve(relative).normalize(), sourceFiles);
			}
		}
		collectTypeCandidates(sourceRoot, sourceRoot.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME), sourceFiles);

		for (final var sourceFile : sourceFiles.entrySet()) {
			final Path file = sourceFile.getKey();
			if (!file.toRealPath().startsWith(sourceRoot)) {
				throw new IOException("UAO source outside the library folder: " + file); //$NON-NLS-1$
			}
			final String fileName = file.getFileName().toString();
			final String targetName = "XML".equals(getExtension(fileName)) ? detectXmlTypeFileName(file) : fileName; //$NON-NLS-1$
			if (targetName == null) {
				continue;
			}
			final Path relative = sourceFile.getValue().relativize(file);
			final Path target = destTypelib.resolve(relative).resolveSibling(targetName).normalize();
			if (!target.startsWith(destTypelib)) {
				throw new IOException("UAO type outside the destination folder: " + target); //$NON-NLS-1$
			}
			Files.createDirectories(target.getParent());
			Files.copy(file, target);
			LibraryPermission.setPathReadOnly(target);
		}
	}

	private static void collectTypeCandidates(final Path sourceRoot, final Path source, final Map<Path, Path> out)
			throws IOException {
		if (Files.notExists(source)) {
			return;
		}
		if (!source.toRealPath().startsWith(sourceRoot)) {
			throw new IOException("UAO source outside the library folder: " + source); //$NON-NLS-1$
		}
		// Directory entries are package roots. Standalone files keep their module-relative path.
		final Path packageRoot = Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) ? source : sourceRoot;
		Files.walkFileTree(source, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
				final String ext = getExtension(file.getFileName().toString());
				if (attrs.isRegularFile() && (LibraryManager.TYPE_ENDINGS.contains(ext) || "XML".equals(ext))) { //$NON-NLS-1$
					out.merge(file, packageRoot, (current, candidate) -> candidate.startsWith(current) ? candidate : current);
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static String detectXmlTypeFileName(final Path file) throws IOException {
		final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
		try (var stream = Files.newInputStream(file)) {
			final XMLStreamReader reader = factory.createXMLStreamReader(stream);
			try {
				while (reader.hasNext()) {
					if (reader.next() == XMLStreamConstants.START_ELEMENT) {
						return typeFileName(reader, file);
					}
				}
				return null;
			} finally {
				reader.close();
			}
		} catch (final XMLStreamException e) {
			throw new IOException("Could not read the XML root element of " + file, e); //$NON-NLS-1$
		}
	}

	private static String typeFileName(final XMLStreamReader reader, final Path file) throws IOException {
		final String ending = XML_TYPE_ENDINGS.get(reader.getLocalName());
		if (ending == null) {
			return null;
		}
		final String name = reader.getAttributeValue("", LibraryElementTags.NAME_ATTRIBUTE); //$NON-NLS-1$
		final String fileName = file.getFileName().toString();
		final String base = name == null || name.isBlank() ? fileName.substring(0, fileName.lastIndexOf('.'))
				: name.trim();
		if (base.indexOf('/') >= 0 || base.indexOf('\\') >= 0) {
			throw new IOException("Invalid UAO type name in " + file + ": " + base); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return base + "." + ending; //$NON-NLS-1$
	}

	private static String getExtension(final String name) {
		final int dot = name.lastIndexOf('.');
		return dot >= 0 ? name.substring(dot + 1).toUpperCase(Locale.ROOT) : ""; //$NON-NLS-1$
	}

	private static String normalizeRelPathOrNull(final String s) {
		if (s == null || s.isBlank()) {
			return null;
		}
		String v = s.trim().replace('\\', '/');
		while (v.startsWith("./")) { //$NON-NLS-1$
			v = v.substring(2);
		}
		if (v.startsWith("/") || v.contains(":/")) { //$NON-NLS-1$ //$NON-NLS-2$
			return null;
		}
		if (v.contains("../") || v.startsWith("..")) { //$NON-NLS-1$ //$NON-NLS-2$
			return null;
		}
		return v;
	}

	private static void deleteFolderIfExists(final Path folder) throws IOException {
		if (Files.notExists(folder, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
				if (attrs.isRegularFile()) {
					LibraryPermission.setPathEditable(file);
				}
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(final Path dir, final IOException exc) throws IOException {
				if (exc != null) {
					throw exc;
				}
				LibraryPermission.setPathEditable(dir);
				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}
}
