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
package org.eclipse.fordiac.ide.library.export;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.MessageFormat;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.model.library.Library;
import org.eclipse.fordiac.ide.library.model.library.LibraryElement;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.typelibrary.DocumentationAssetHelper;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.model.util.LibraryElementHashException;

public class LibraryExporter {

	public enum TypeSelection {
		ALL_TYPES, INCLUDE_EXCLUDE_PATTERNS
	}

	public record TypeSelectionResult(List<TypeEntry> included, List<TypeEntry> excluded) {
		public int getIncludedCount() {
			return included.size();
		}

		public int getExcludedCount() {
			return excluded.size();
		}
	}

	private final String outputDirectory;
	private final Library library;
	private final String version;
	private final String author;
	private final boolean exportAsSIFB;

	public static TypeSelectionResult getTypes(final IProject project, final Library library,
			final TypeSelection selection) {

		final IPath typeLibraryPath = project.getFolder(TypeLibraryTags.TYPE_LIB_FOLDER_NAME).getFullPath();

		final Predicate<TypeEntry> filter = switch (selection) {
		case ALL_TYPES -> _ -> true;
		case INCLUDE_EXCLUDE_PATTERNS -> createPackageFilter(library);
		};

		final Map<Boolean, List<TypeEntry>> partition = TypeLibraryManager.INSTANCE.getTypeLibrary(project)
				.getAllTypes().filter(type -> type.getFile() != null)
				.filter(type -> typeLibraryPath.isPrefixOf(type.getFile().getFullPath()))
				.collect(Collectors.partitioningBy(filter));

		return new TypeSelectionResult(partition.get(Boolean.TRUE), partition.get(Boolean.FALSE));
	}

	public static TypeSelectionResult getTypesSorted(final IProject project, final Library library,
			final TypeSelection selection) {

		final Comparator<TypeEntry> comparator = Comparator
				.comparing(TypeEntry::getPackageName, Comparator.nullsLast(PACKAGE_NAME_COMPARATOR))
				.thenComparing(TypeEntry::getFullTypeName);

		final TypeSelectionResult result = getTypes(project, library, selection);

		return new TypeSelectionResult(result.included().stream().sorted(comparator).toList(),
				result.excluded().stream().sorted(comparator).toList());
	}

	public LibraryExporter(final String outputDirectory, final boolean exportSIFB, final Library library,
			final String version) {
		this(outputDirectory, exportSIFB, library, version, ManifestHelper.getConfiguredAuthor(null));
	}

	public LibraryExporter(final String outputDirectory, final boolean exportSIFB, final Library library,
			final String version, final String author) {
		this.outputDirectory = outputDirectory;
		this.exportAsSIFB = exportSIFB;
		this.library = library;
		this.version = version;
		this.author = author;
	}

	public void export(final List<TypeEntry> types, final IProgressMonitor monitor) throws IOException {
		final SubMonitor progress = SubMonitor.convert(monitor,
				MessageFormat.format(Messages.LibraryExporter_ExportingLibrary, library.getSymbolicName()), 2);

		final Path rootDir = createLibraryRoot();
		createLibraryManifest(rootDir, progress.split(1));
		exportTypes(rootDir, types, progress.split(1));
	}

	private Path createLibraryRoot() throws IOException {
		return Files.createDirectories(Path.of(outputDirectory, getLibraryName()));
	}

	private void createLibraryManifest(final Path rootDir, final SubMonitor progress) throws IOException {
		ManifestHelper.createLibraryManifest(rootDir, library, version, author);
		progress.worked(1);
	}

	private void exportTypes(final Path rootDir, final List<TypeEntry> types, final SubMonitor monitor)
			throws IOException {
		final SubMonitor progress = SubMonitor.convert(monitor, Messages.LibraryExporter_ExportingTypes, types.size());

		final Path targetFolder = rootDir.resolve("typelib"); //$NON-NLS-1$

		// re-export has to clear directory because -> export all types ->
		// export with pattern -> old files remain
		deleteDirectory(targetFolder);
		Files.createDirectories(targetFolder);

		for (final TypeEntry typeEntry : types) {
			if (progress.isCanceled()) {
				throw new OperationCanceledException();
			}

			progress.subTask(typeEntry.getFullTypeName());
			exportType(typeEntry, targetFolder);
			progress.worked(1);
		}
	}

	private void exportType(final TypeEntry typeEntry, final Path targetFolder) throws IOException {
		final IFile sourceFile = typeEntry.getFile();
		Path targetFile = targetFolder.resolve(getTargetPath(typeEntry));

		Files.createDirectories(targetFile.getParent());

		if (exportAsSIFB && canExportAsSIFB(typeEntry)) {
			try {
				LibraryExportUtil.exportTypeAsSIFB(typeEntry, targetFile.getParent().toFile());
				targetFile = targetFile.resolveSibling(LibraryExportUtil.getExportFileName(typeEntry));
			} catch (final LibraryElementHashException e) {
				throw new IOException(e);
			}
		} else {
			copyFileToTarget(sourceFile, targetFile);
		}

		exportDocumentation(sourceFile, targetFile);
	}

	private static void copyFileToTarget(final IFile sourceFile, final Path targetFile) throws IOException {
		try (InputStream input = sourceFile.getContents()) {
			Files.copy(input, targetFile, StandardCopyOption.REPLACE_EXISTING);
		} catch (final CoreException e) {
			throw new IOException(MessageFormat.format(Messages.LibraryExporter_ErrorFile, sourceFile.getFullPath()),
					e);
		}
	}

	private static void exportDocumentation(final IFile sourceFile, final Path targetFile) throws IOException {
		if (!(sourceFile.getParent() instanceof final IFolder folder)) {
			return;
		}

		final IFolder docFolder = folder
				.getFolder(DocumentationAssetHelper.getDocumentationAssetFolderName(sourceFile.getName()));

		if (!docFolder.exists()) {
			return;
		}

		final Path target = targetFile.resolveSibling(
				DocumentationAssetHelper.getDocumentationAssetFolderName(targetFile.getFileName().toString()));

		try {
			copyAssets(docFolder, target);
		} catch (final CoreException e) {
			throw new IOException(MessageFormat.format(Messages.LibraryExporter_ErrorAssets, docFolder.getFullPath()),
					e);
		}
	}

	private static void copyAssets(final IContainer source, final Path target) throws CoreException, IOException {
		Files.createDirectories(target);

		for (final IResource resource : source.members()) {
			final Path destination = target.resolve(resource.getName());

			if (resource instanceof final IContainer container) {
				copyAssets(container, destination);
			} else if (resource instanceof final IFile file) {
				try (InputStream input = file.getContents()) {
					Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	private static boolean canExportAsSIFB(final TypeEntry typeEntry) {
		final EClass eclass = typeEntry.getTypeEClass();
		return eclass == LibraryElementPackage.Literals.SIMPLE_FB_TYPE
				|| eclass == LibraryElementPackage.Literals.COMPOSITE_FB_TYPE
				|| eclass == LibraryElementPackage.Literals.BASIC_FB_TYPE
				|| eclass == LibraryElementPackage.Literals.FUNCTION_FB_TYPE;
	}

	private static Path getTargetPath(final TypeEntry typeEntry) {
		final String packageName = typeEntry.getPackageName();

		if (packageName == null || packageName.isEmpty()) {
			return Path.of(typeEntry.getFile().getName());
		}

		return Path.of(packageName.replace(PackageNameHelper.PACKAGE_NAME_DELIMITER, "/")) //$NON-NLS-1$
				.resolve(typeEntry.getFile().getName());
	}

	private String getLibraryName() {
		return MessageFormat.format("{0}-{1}", library.getSymbolicName(), version); //$NON-NLS-1$
	}

	private static Predicate<TypeEntry> createPackageFilter(final Library library) {
		final Predicate<TypeEntry> included = library.getIncludes() == null
				|| library.getIncludes().getLibraryElement().isEmpty() ? _ -> true
						: matchesAny(library.getIncludes().getLibraryElement());

		final Predicate<TypeEntry> excluded = library.getExcludes() == null ? _ -> false
				: matchesAny(library.getExcludes().getLibraryElement());

		return included.and(Predicate.not(excluded));
	}

	private static Predicate<TypeEntry> matchesAny(final EList<LibraryElement> patterns) {
		return typeEntry -> patterns.stream().anyMatch(
				pattern -> PackageNameMatcher.matchesPattern(typeEntry.getFullTypeName(), pattern.getValue()));
	}

	private static void deleteDirectory(final Path directory) throws IOException {
		if (!Files.exists(directory)) {
			return;
		}

		Files.walkFileTree(directory, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(final Path dir, final IOException exc) throws IOException {
				if (exc != null) {
					throw exc;
				}

				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static final Comparator<String> PACKAGE_NAME_COMPARATOR = (left, right) -> {
		final String[] leftSegments = left.split(PackageNameHelper.PACKAGE_NAME_DELIMITER);
		final String[] rightSegments = right.split(PackageNameHelper.PACKAGE_NAME_DELIMITER);

		for (int i = 0; i < Math.min(leftSegments.length, rightSegments.length); i++) {
			final int result = leftSegments[i].compareTo(rightSegments[i]);
			if (result != 0) {
				return result;
			}
		}

		return Integer.compare(leftSegments.length, rightSegments.length);
	};

}
