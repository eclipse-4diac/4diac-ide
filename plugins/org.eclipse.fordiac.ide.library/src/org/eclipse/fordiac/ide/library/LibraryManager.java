/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH and others, Osoft e.U., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner - initial API and implementation and/or initial documentation
 *   Alexander Fedorov (ArSysOp) - fix "Uncontrolled data used in path expression"
 *   Michael Oberlehner - use configured library package downloader providers
 *   Kaavya Manimathavan - remove stale library cache entries on polling file watchers
 *   Michael Oberlehner - look up the library sources once per dependency resolution
 *   Tim Grocki - import the newest version of a standard library
 *******************************************************************************/
package org.eclipse.fordiac.ide.library;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream.Filter;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IPathVariableManager;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.resources.WorkspaceJob;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.core.runtime.URIUtil;
import org.eclipse.core.runtime.jobs.IJobChangeEvent;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobChangeAdapter;
import org.eclipse.equinox.p2.operations.IProfileChangeJob;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.library.Required;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.preferences.LibraryPreferenceConstants;
import org.eclipse.fordiac.ide.model.errormarker.ErrorMarkerBuilder;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.errormarker.FordiacMarkerHelper;
import org.eclipse.fordiac.ide.model.preferences.PreferenceProvider;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

public enum LibraryManager {

	INSTANCE;

	private static final String UPDATE_JOB_NAME = "Updating Software"; //$NON-NLS-1$

	public static final String LIB_TYPELIB_FOLDER_NAME = "typelib"; //$NON-NLS-1$
	public static final String PACKAGE_DOWNLOAD_DIRECTORY = ".download"; //$NON-NLS-1$
	public static final String EXTRACTED_LIB_DIRECTORY = ".lib"; //$NON-NLS-1$
	private static final String MACOS_METADATA_FOLDER = "__MACOSX"; //$NON-NLS-1$
	/**
	 * Folder in {@link #EXTRACTED_LIB_DIRECTORY} for the extraction, on the same file
	 * system as the libraries. A library is staged one level deeper, so it is never
	 * found as a library.
	 */
	private static final String STAGING_DIRECTORY = ".staging"; //$NON-NLS-1$
	public static final String MANIFEST = "MANIFEST.MF"; //$NON-NLS-1$
	public static final String DOWNLOADER_EXTENSION = "org.eclipse.fordiac.ide.library.LibraryPackageDownloader"; //$NON-NLS-1$

	private final java.net.URI workspaceLibraryURI = java.net.URI.create("WORKSPACE_LOC/" + EXTRACTED_LIB_DIRECTORY); //$NON-NLS-1$

	private final Path workspacePath = ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toPath();
	private final Path libraryPath = workspacePath.resolve(EXTRACTED_LIB_DIRECTORY);
	private final Path archivePath = workspacePath.resolve(PACKAGE_DOWNLOAD_DIRECTORY);

	private final java.net.URI standardLibraryUri = java.net.URI.create("ECLIPSE_HOME/" + TypeLibraryTags.TYPE_LIBRARY); //$NON-NLS-1$
	private final Path standardLibraryPath = getStandardLibPath();

	public static final String ZIP_SUFFIX = ".zip"; //$NON-NLS-1$
	public static final Set<String> TYPE_ENDINGS = Set.of(TypeLibraryTags.ADAPTER_TYPE_FILE_ENDING,
			TypeLibraryTags.ATTRIBUTE_TYPE_FILE_ENDING, TypeLibraryTags.DATA_TYPE_FILE_ENDING,
			TypeLibraryTags.DEVICE_TYPE_FILE_ENDING, TypeLibraryTags.FB_TYPE_FILE_ENDING,
			TypeLibraryTags.FC_TYPE_FILE_ENDING, TypeLibraryTags.GLOBAL_CONST_FILE_ENDING,
			TypeLibraryTags.RESOURCE_TYPE_FILE_ENDING, TypeLibraryTags.SEGMENT_TYPE_FILE_ENDING,
			TypeLibraryTags.SUBAPP_TYPE_FILE_ENDING, TypeLibraryTags.SYSTEM_TYPE_FILE_ENDING);
	private static final Filter<Path> ARCHIVE_DIR_FILTER = entry -> (Files.isDirectory(entry)
			|| entry.getFileName().toString().endsWith(ZIP_SUFFIX));
	private static final Path[] EMPTY_PATH_ARRAY = new Path[0];

	public static final VersionRange ALL_RANGE = new VersionRange(VersionRange.LEFT_CLOSED, Version.emptyVersion, null,
			VersionRange.RIGHT_CLOSED);

	private WatchService watchService;
	private final AtomicBoolean standardLibraryResolutionEnabled = new AtomicBoolean(true);
	private final Map<String, List<LibraryRecord>> stdlibraries = new ConcurrentHashMap<>();
	private final HashMap<String, List<LibraryRecord>> libraries = new HashMap<>();

	public static final Object FAMILY_FORDIAC_LIBRARY = new Object();

	private record LibraryManagerData(Map<String, DependencyNode> dependencyNodes,
			Map<String, ResolveNode> resolveNodes, Map<String, LinkedLibrary> linked,
			Map<String, List<Version>> referenced, DownloadSources sources) {
		public static LibraryManagerData init() {
			return new LibraryManagerData(new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(),
					new DownloadSources());
		}
	}

	/**
	 * The library sources of one operation, looked up on first use. Reusing the
	 * downloaders lets each of them load its catalogue once per operation instead
	 * of once per downloaded library.
	 */
	static final class DownloadSources {
		private LibraryPackageDownloaderProvider.Result result;

		LibraryPackageDownloaderProvider.Result get() {
			if (result == null) {
				result = new LibraryPackageDownloaderProvider().getActiveDownloaders();
				if (!result.status().isOK()) {
					ILog.get().log(result.status());
				}
			}
			return result;
		}
	}

	LibraryManager() {
		initLibraryMap(stdlibraries, standardLibraryPath, standardLibraryUri);
		if (!Files.exists(libraryPath)) {
			try {
				Files.createDirectory(libraryPath);
			} catch (final IOException e) {
				ILog.get().error("Cannot create lib path!", e); //$NON-NLS-1$
			}
		}
		initLibraryMap(libraries, libraryPath, workspaceLibraryURI);
		try {
			watchService = FileSystems.getDefault().newWatchService();
			libraryPath.register(watchService, StandardWatchEventKinds.ENTRY_CREATE,
					StandardWatchEventKinds.ENTRY_DELETE);
		} catch (final IOException e) {
			ILog.get().error("Cannot register watch watch service!", e); //$NON-NLS-1$
		}

		LibraryPermission.setLibReadOnly(standardLibraryPath);
		initP2UpdateListener();
	}

	private void initP2UpdateListener() {
		Job.getJobManager().addJobChangeListener(new JobChangeAdapter() {
			@Override
			public void aboutToRun(final IJobChangeEvent event) {
				if (isUpdateProvisioningJob(event.getJob())) {
					standardLibraryResolutionEnabled.set(false);
				}
			}

			@Override
			public void done(final IJobChangeEvent event) {
				if (isUpdateProvisioningJob(event.getJob())) {
					standardLibraryResolutionEnabled.set(true);
				}
			}

		});
	}

	/**
	 * Poll the {@link WatchService} for changes in the library folder and react
	 * accordingly
	 */
	private void checkLibChanges(final SubMonitor progress) {
		progress.beginTask(Messages.LibraryManager_ChekForLibraryChanges, 10);
		if (watchService == null) {
			return;
		}
		final WatchKey watchKey = watchService.poll();
		if (watchKey == null) {
			return;
		}

		final var events = watchKey.pollEvents();
		progress.setWorkRemaining(events.size());
		events.forEach(event -> {
			try {
				if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE
						|| event.kind() == StandardWatchEventKinds.ENTRY_DELETE) {
					refreshLibrary(libraryPath.resolve((Path) event.context()));
				} else { // Overflow -> reinitialise libraries to ensure correct state
					synchronized (libraries) {
						initLibraryMap(libraries, libraryPath, workspaceLibraryURI);
					}
					return;
				}
				progress.worked(1);
			} catch (final IOException e) {
				// empty
			}
		});
		watchKey.reset();
	}

	/**
	 * Initialize map with all libraries contained in the folder specified
	 *
	 * @param map     map to initialize
	 * @param path    path to folder
	 * @param baseURI URI to use as base
	 */
	private static void initLibraryMap(final Map<String, List<LibraryRecord>> map, final Path path,
			final java.net.URI baseURI) {
		map.clear();
		try (var stream = Files.newDirectoryStream(path, (Filter<? super Path>) Files::isDirectory)) {
			for (final Path folder : stream) {
				addLibrary(map, folder, baseURI);
			}
		} catch (final IOException e) {
			// empty
		}
	}

	/**
	 * Add {@link LibraryRecord} to the given map based on the {@link Path}
	 *
	 * @param map     target map
	 * @param path    path of the library folder
	 * @param baseUri URI to use as base
	 * @throws IOException if an I/O error occurs
	 */
	private static void addLibrary(final Map<String, List<LibraryRecord>> map, final Path path,
			final java.net.URI baseUri) throws IOException {
		try (var folderStream = Files.newDirectoryStream(path, MANIFEST)) {
			final Iterator<Path> it = folderStream.iterator();
			if (it.hasNext()) {
				final Manifest manifest = ManifestHelper.getManifest(it.next());
				if (manifest != null && ManifestHelper.isLibrary(manifest) && manifest.getProduct() != null
						&& manifest.getProduct().getSymbolicName() != null) {
					map.computeIfAbsent(manifest.getProduct().getSymbolicName(), _ -> new ArrayList<>())
							.add(new LibraryRecord(manifest.getProduct().getSymbolicName(),
									manifest.getProduct().getName(),
									manifest.getProduct().getVersionInfo().getVersion(),
									manifest.getProduct().getComment(), path,
									URIUtil.append(baseUri, path.getFileName().toString())));
				}
			}
		}
	}

	/**
	 * Refresh the cached library at the given path from its current file system state.
	 *
	 * @param path path of the library folder
	 * @throws IOException if an I/O error occurs
	 */
	private void refreshLibrary(final Path path) throws IOException {
		synchronized (libraries) {
			libraries.values().forEach(records -> records.removeIf(record -> record.path().equals(path)));
			libraries.values().removeIf(List::isEmpty);
			if (Files.isDirectory(path)) {
				addLibrary(libraries, path, workspaceLibraryURI);
			}
		}
	}

	/**
	 * Extract library archive into the {@link #EXTRACTED_LIB_DIRECTORY} folder
	 *
	 * <p>
	 * See {@link #importLibrary} for automatic import into the given
	 * {@link IProject}
	 *
	 * @param path       path of the archive file to import (only .zip)
	 * @param project    project to import the library into after extracting
	 *                   (irrelevant if {@code autoImport} is false)
	 * @param autoImport if library should be automatically imported into project
	 * @param resolve    define if dependencies should get resolved on import
	 *                   (irrelevant if {@code autoImport} is false)
	 * @return {@link java.net.URI} of the extracted library folder
	 * @throws IOException if an I/O error occurs
	 */
	public java.net.URI extractLibrary(final Path path, final IProject project, final boolean autoImport,
			final boolean resolve) throws IOException {
		if (path == null) {
			throw new FileNotFoundException("Archive path not provided"); //$NON-NLS-1$
		}

		final Path archive = path.toRealPath();

		if (!Files.isRegularFile(archive)) {
			throw new FileNotFoundException("Archive file does not exist: " + archive); //$NON-NLS-1$
		}

		ILog.get().info("Extracting library at " + archive); //$NON-NLS-1$
		final byte[] buffer = new byte[1024];
		final String folderName;
		final Path extractedFolder;
		// The archive is extracted into a staging folder first. The installed library is
		// only replaced when the whole archive was extracted.
		final Path stagingRoot = libraryPath.resolve(STAGING_DIRECTORY);
		Files.createDirectories(stagingRoot);
		final Path staging = Files.createTempDirectory(stagingRoot, "extract-"); //$NON-NLS-1$
		try {
			try (InputStream inputStream = Files.newInputStream(archive);
					ZipInputStream zipInputStream = new ZipInputStream(inputStream)) {
				ZipEntry entry = nextContentEntry(zipInputStream);
				if (entry == null) {
					throw new IOException("Archive does not contain a library folder: " + archive.getFileName()); //$NON-NLS-1$
				}
				// the library folder is the first path segment of the first entry; never the
				// library root itself
				extractedFolder = libraryFolderOf(libraryPath, entry);
				folderName = extractedFolder.getFileName().toString();
				if (STAGING_DIRECTORY.equalsIgnoreCase(folderName)) {
					throw new IOException("Archive uses a reserved folder name: " + entry.getName()); //$NON-NLS-1$
				}
				final Path stagedFolder = staging.resolve(folderName);
				Files.createDirectories(stagedFolder);
				while (entry != null) {
					final Path target = newPath(libraryPath, entry);
					if (!target.startsWith(extractedFolder)) {
						// a library is one folder; another folder could be the one of another library
						throw new IOException("Entry is not inside the library folder " + folderName //$NON-NLS-1$
								+ ": " + entry.getName()); //$NON-NLS-1$
					}
					extractEntry(zipInputStream, entry, stagedFolder.resolve(extractedFolder.relativize(target)),
							buffer);
					entry = nextContentEntry(zipInputStream);
				}
			}
			// The path of the library as the library map knows it. Two extractions of the same
			// library must not move its folder at the same time, and the map is updated before
			// anyone can read it again.
			final Path installedFolder = libraryPath.resolve(folderName);
			Path backup = null;
			try {
				synchronized (libraries) {
					backup = replaceLibraryFolder(staging.resolve(folderName), installedFolder, stagingRoot);
					// File system notifications may arrive after the dependency is resolved.
					refreshLibrary(installedFolder);
				}
			} finally {
				if (backup != null) {
					deleteQuietly(backup);
				}
			}
		} finally {
			deleteQuietly(staging);
		}
		checkLibChanges(SubMonitor.convert(null));

		final java.net.URI importURI = URIUtil.append(workspaceLibraryURI, folderName);

		if (autoImport && project != null) {
			// Parent's name because we want package-version name when importing
			importLibrary(project, importURI, true, resolve);
		}
		return importURI;
	}

	/** Write a directory or the content of a file entry of the archive to {@code newFile}. */
	private static void extractEntry(final ZipInputStream zipInputStream, final ZipEntry entry, final Path newFile,
			final byte[] buffer) throws IOException {
		if (isDirectoryEntry(entry)) {
			if (!Files.isDirectory(newFile)) {
				Files.createDirectories(newFile);
			}
			return;
		}
		final Path parent = newFile.getParent();
		if (!Files.isDirectory(parent)) {
			Files.createDirectories(parent);
		}
		try (OutputStream fileOutputStream = Files.newOutputStream(newFile)) {
			int len;
			while ((len = zipInputStream.read(buffer)) > 0) {
				fileOutputStream.write(buffer, 0, len);
			}
		}
		LibraryPermission.setPathReadOnly(newFile);
	}

	/**
	 * Replace the library folder with the staged one. An existing folder is moved
	 * to a backup first and moved back if the staged folder cannot be put in place.
	 *
	 * @return the folder with the backup that the caller deletes, or {@code null}
	 *         if there was no library folder before
	 */
	private static Path replaceLibraryFolder(final Path staged, final Path target, final Path stagingRoot)
			throws IOException {
		if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
			Files.createDirectories(target.getParent());
			Files.move(staged, target);
			return null;
		}
		final Path backupFolder = Files.createTempDirectory(stagingRoot, "backup-"); //$NON-NLS-1$
		final Path backup = backupFolder.resolve(target.getFileName());
		try {
			Files.move(target, backup);
		} catch (final IOException | RuntimeException e) {
			// for example a file of the installed library is in use: it stays as it is
			deleteQuietly(backupFolder);
			throw e;
		}
		try {
			Files.move(staged, target);
		} catch (final IOException | RuntimeException e) {
			try {
				Files.move(backup, target);
			} catch (final IOException | RuntimeException restoreError) {
				e.addSuppressed(restoreError);
				ILog.get().error("The previous library folder could not be restored, it is kept in " + backup, //$NON-NLS-1$
						restoreError);
				throw e;
			}
			deleteQuietly(backupFolder);
			throw e;
		}
		return backupFolder;
	}

	private static void deleteQuietly(final Path folder) {
		try {
			deleteLibFolder(folder);
		} catch (final IOException e) {
			ILog.get().warn("Could not delete " + folder, e); //$NON-NLS-1$
		}
	}

	/**
	 * Get the next entry of the archive that belongs to a library folder. Skipped
	 * are the entries that are not content of a library: the library root itself
	 * (for example {@code ./}), files directly in the root of the archive (such as
	 * {@code LICENSE} or {@code .DS_Store}) and the {@code __MACOSX} metadata folder
	 * that macOS adds to archives. Entries outside of the target folder are
	 * returned, so that {@link #newPath} rejects them.
	 */
	private ZipEntry nextContentEntry(final ZipInputStream zipInputStream) throws IOException {
		ZipEntry entry = zipInputStream.getNextEntry();
		while (entry != null && !isLibraryContent(libraryPath, entry)) {
			entry = zipInputStream.getNextEntry();
		}
		return entry;
	}

	private static boolean isLibraryContent(final Path destinationDir, final ZipEntry zipEntry) {
		if (isUnsafeName(zipEntry)) {
			return true; // not ignored: newPath rejects it
		}
		final Path normalizedDestinationDir = destinationDir.toAbsolutePath().normalize();
		final Path destPath;
		try {
			destPath = normalizedDestinationDir.resolve(zipEntry.getName().replace('\\', '/')).normalize();
		} catch (final InvalidPathException e) {
			return true; // not ignored: newPath rejects it
		}
		if (!destPath.startsWith(normalizedDestinationDir)) {
			return true; // not ignored: newPath rejects it
		}
		final Path relative = normalizedDestinationDir.relativize(destPath);
		if (relative.getNameCount() == 0 || relative.getName(0).toString().isEmpty()
				|| MACOS_METADATA_FOLDER.equals(relative.getName(0).toString())) {
			return false;
		}
		return relative.getNameCount() > 1 || isDirectoryEntry(zipEntry);
	}

	/**
	 * An entry name with a parent segment ({@code ..}) is never valid: after the
	 * normalization it could name a folder of another library. The same holds for
	 * an absolute name.
	 */
	private static boolean isUnsafeName(final ZipEntry zipEntry) {
		final String name = zipEntry.getName().replace('\\', '/');
		if (name.startsWith("/") || (name.length() > 1 && name.charAt(1) == ':')) { //$NON-NLS-1$
			return true; // an absolute name is not relative to the library store either
		}
		for (final String segment : name.split("/")) { //$NON-NLS-1$
			if ("..".equals(segment)) { //$NON-NLS-1$
				return true;
			}
		}
		return false;
	}

	/**
	 * Archives written on Windows may separate the entry names with a backslash,
	 * so a directory entry does not necessarily end with a slash
	 */
	private static boolean isDirectoryEntry(final ZipEntry zipEntry) {
		return zipEntry.isDirectory() || zipEntry.getName().endsWith("\\"); //$NON-NLS-1$
	}

	/**
	 * Get the library folder an entry belongs to: the first path segment below
	 * {@code destinationDir}. The result is always a folder inside
	 * {@code destinationDir}, never {@code destinationDir} itself.
	 */
	private static Path libraryFolderOf(final Path destinationDir, final ZipEntry zipEntry) throws IOException {
		final Path normalizedDestinationDir = destinationDir.toAbsolutePath().normalize();
		final Path relative = normalizedDestinationDir.relativize(newPath(destinationDir, zipEntry));
		if (relative.getNameCount() == 0 || relative.getName(0).toString().isEmpty()) {
			throw new IOException("Entry does not name a library folder: " + zipEntry.getName()); //$NON-NLS-1$
		}
		return normalizedDestinationDir.resolve(relative.getName(0).toString());
	}

	private static void deleteLibFolder(final Path folder) throws IOException {
		if (Files.exists(folder)) {
			Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
					LibraryPermission.setPathEditable(file);
					Files.delete(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(final Path dir, final IOException exc) throws IOException {
					LibraryPermission.setPathEditable(dir);
					Files.delete(dir);
					return FileVisitResult.CONTINUE;
				}

			});
		}
	}

	/**
	 * Create new {@link Path} for {@link ZipEntry} and ensure it stays in
	 * {@code destinationDir}
	 *
	 * @param destinationDir base directory to put the entry into
	 * @param zipEntry       zip entry to base the path on
	 * @return appropriate path
	 * @throws IOException if an I/O error occurs
	 */
	private static Path newPath(final Path destinationDir, final ZipEntry zipEntry) throws IOException {
		if (isUnsafeName(zipEntry)) {
			// the name may not lead into another folder, also not if the result is inside the target dir
			throw new IOException("Entry is outside of the target dir: " + zipEntry.getName()); //$NON-NLS-1$
		}
		final Path normalizedDestinationDir = destinationDir.toAbsolutePath().normalize();
		final String entryName = zipEntry.getName().replace('\\', '/');
		final Path destPath;
		try {
			destPath = normalizedDestinationDir.resolve(entryName).normalize();
		} catch (final InvalidPathException e) {
			throw new IOException("Entry has an invalid name: " + zipEntry.getName(), e); //$NON-NLS-1$
		}

		if (!destPath.startsWith(normalizedDestinationDir)) {
			throw new IOException("Entry is outside of the target dir: " + zipEntry.getName()); //$NON-NLS-1$
		}
		return destPath;
	}

	/**
	 * Import library into {@link IProject}
	 *
	 * @param project target project
	 * @param uri     URI of the library folder
	 * @param update  define if a dependency gets created/updated in the
	 *                {@link Manifest}
	 * @param resolve define if dependencies should get resolved on import
	 *
	 * @return {@code true}, if library was successfully imported
	 */
	public boolean importLibrary(final IProject project, final java.net.URI uri, final boolean update,
			final boolean resolve) {
		boolean imported = false;

		ILog.get().info("Importing library at " + uri + " into project " + project.getName() + " (update=" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				+ update + ", resolve=" + resolve + ")"); //$NON-NLS-1$ //$NON-NLS-2$

		checkLibChanges(SubMonitor.convert(null));
		final IPathVariableManager varMan = project.getPathVariableManager();
		final java.net.URI resolvedUri = varMan.resolveURI(uri);
		final Path path = Paths.get(resolvedUri);
		if (!Files.isDirectory(path) || Files.notExists(path.resolve(LIB_TYPELIB_FOLDER_NAME))) {
			return false;
		}
		final Manifest libManifest = ManifestHelper.getFolderManifest(path);
		if (libManifest == null) {
			return false;
		}
		final Manifest projManifest = ManifestHelper.getOrCreateProjectManifest(project);
		if (projManifest == null) {
			return false;
		}
		final IFolder libDirectory = project
				.getFolder(uri.getPath().startsWith(standardLibraryUri.getPath())
						? TypeLibraryTags.STANDARD_LIB_FOLDER_NAME
						: TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME)
				.getFolder(libManifest.getProduct().getSymbolicName());

		final java.net.URI libUri = URIUtil.append(uri, LIB_TYPELIB_FOLDER_NAME);
		final java.net.URI manUri = URIUtil.append(uri, MANIFEST);
		try {
			libDirectory.createLink(libUri, IResource.REPLACE, null);
			final IFile man = libDirectory.getFile(MANIFEST);
			man.createLink(manUri, IResource.HIDDEN | IResource.REPLACE, null);
			if (update) {
				ManifestHelper.updateDependency(projManifest,
						ManifestHelper.createRequired(libManifest.getProduct().getSymbolicName(),
								libManifest.getProduct().getVersionInfo().getVersion()));
				projManifest.eResource().save(null);
			}
			imported = true;
		} catch (final CoreException | IOException e) {
			ILog.get().error(MessageFormat.format(Messages.ImportFailedOnLinkCreation, e.getMessage()), e);
		}

		return imported;
	}

	/**
	 * Import the newest available version of a standard library into
	 * {@link IProject} and add its dependency to the {@link Manifest}
	 *
	 * <p>
	 * If the project already depends on the library, its dependency is left
	 * unchanged and the library builder resolves it
	 *
	 * @param project      target project
	 * @param symbolicName symbolic name of the standard library
	 *
	 * @return {@code true}, if the project already depends on the library or the
	 *         library was successfully imported
	 */
	public boolean importStandardLibrary(final IProject project, final String symbolicName) {
		final Manifest projManifest = ManifestHelper.getContainerManifest(project);
		if (projManifest != null && projManifest.getDependencies() != null && projManifest.getDependencies()
				.getRequired().stream().anyMatch(required -> symbolicName.equals(required.getSymbolicName()))) {
			return true;
		}
		final LibraryRecord library = getLibraryRecord(stdlibraries, symbolicName, ALL_RANGE);
		return library != null && importLibrary(project, library.uri(), true, false);
	}

	/**
	 * Import multiple libraries into {@link IProject}
	 *
	 * @param project target project
	 * @param uris    URIs of libraries
	 * @param resolve define if dependencies should get resolved on import
	 */
	public void importLibraries(final IProject project, final Collection<java.net.URI> uris, final boolean resolve) {
		for (final java.net.URI uri : uris) {
			importLibrary(project, uri, true, resolve);
		}
	}

	/**
	 * List the filtered contents of the standard archive folder
	 *
	 * @return array of paths
	 */
	public Path[] listDirectoriesContainingArchives() {
		return listArchiveFolders(archivePath);
	}

	/**
	 * Lists the filtered contents of the given folder - only directories and
	 * archives
	 *
	 * @param path folder path
	 * @return array of paths
	 */
	@SuppressWarnings("static-method")
	public Path[] listArchiveFolders(final Path path) {
		if (!Files.isDirectory(path)) {
			return EMPTY_PATH_ARRAY;
		}
		final List<Path> content = new LinkedList<>();
		try (var stream = Files.newDirectoryStream(path, ARCHIVE_DIR_FILTER)) {
			stream.forEach(content::add);
		} catch (final IOException e) {
			// empty
		}

		return content.toArray(EMPTY_PATH_ARRAY);
	}

	/**
	 * Returns a map of the standard libraries embedded in the distribution
	 *
	 * @return map of libraries
	 */
	public Map<String, List<LibraryRecord>> getStandardLibraries() {
		return new HashMap<>(stdlibraries);
	}

	/**
	 * Returns a map of the libraries in the library folder
	 *
	 * @return map of libraries
	 */
	public Map<String, List<LibraryRecord>> getExtractedLibraries() {
		checkLibChanges(SubMonitor.convert(null));
		synchronized (libraries) {
			// The polling WatchService (e.g. on macOS) can miss folders that are created and deleted
			// between two scans, so drop cached libraries whose folder no longer exists.
			libraries.values().forEach(records -> records.removeIf(r -> !Files.isDirectory(r.path())));
			libraries.values().removeIf(List::isEmpty);
			final Map<String, List<LibraryRecord>> snapshot = new HashMap<>();
			libraries.forEach((name, records) -> snapshot.put(name, new ArrayList<>(records)));
			return snapshot;
		}
	}

	/**
	 * Uses the active {@link ILibraryPackageDownloader downloaders} of all
	 * library sources (see {@link LibraryPackageDownloaderProvider}) to download specified
	 * library. Will download the latest version if versionRange is {@code null} or
	 * empty.
	 *
	 * <p>
	 * See {@link ILibraryPackageDownloader#downloadLibrary} for more info
	 *
	 * @param symbolicName symbolic name of library
	 * @param versionRange version range of library
	 * @param preferred    preferred version of library (ignored if {@code null} or
	 *                     outside version range)
	 * @param project      project to import the library into after extracting
	 *                     (irrelevant if {@code autoImport} is false)
	 * @param autoImport   if library should be automatically imported into project
	 * @param resolve      define if dependencies should get resolved on import
	 *                     (irrelevant if {@code autoImport} is false)
	 * @param downloadSources the library sources of the current operation
	 * @param progress     SubMonitor for progress report
	 * @return {@link java.net.URI} of the extracted library folder encapsulated in
	 *         a {@link DownloadResult}
	 */
	private DownloadResult<java.net.URI> libraryDownload(final String symbolicName, final VersionRange versionRange,
			final Version preferred, final IProject project, final boolean autoImport, final boolean resolve,
			final DownloadSources downloadSources, final SubMonitor progress) throws OperationCanceledException {
		progress.setTaskName(MessageFormat.format(Messages.LibraryManager_LibraryDownload, symbolicName));
		ILog.get().info("Attempting to download library " + symbolicName + " with version " + versionRange //$NON-NLS-1$ //$NON-NLS-2$
				+ " preferring " + preferred + " Project: " + project.getName()); //$NON-NLS-1$ //$NON-NLS-2$

		final var sources = downloadSources.get();
		final List<ILibraryPackageDownloader> downloaders = sources.downloaders();

		DownloadResult<Path> dlResult;
		final StringBuilder errors = new StringBuilder();
		for (final IStatus status : sources.status().getChildren()) {
			errors.append(" | ").append(status.getMessage()); //$NON-NLS-1$
		}
		final VersionRange range = (versionRange == null || versionRange.isEmpty()) ? ALL_RANGE : versionRange;
		final Version pref = (preferred != null && range.includes(preferred)) ? preferred : null;
		progress.setWorkRemaining(downloaders.size());
		for (final var downloader : downloaders) {
			try {
				dlResult = downloader.downloadLibrary(symbolicName, range, pref, progress.split(1));
				if (dlResult.status() == DownloadResult.Status.OK) {
					return new DownloadResult<>(extractLibrary(dlResult.result(), project, autoImport, resolve));
				}
				// ignore NO_CONFIG
				if (dlResult.status() == DownloadResult.Status.NOT_FOUND
						|| dlResult.status() == DownloadResult.Status.CONFIG_ERROR
						|| dlResult.status() == DownloadResult.Status.ERROR) {
					errors.append(" | "); //$NON-NLS-1$
					errors.append(downloader.getName());
					errors.append(": "); //$NON-NLS-1$
					errors.append(symbolicName);
					errors.append(" "); //$NON-NLS-1$
					errors.append(dlResult.message());
				}
			} catch (final IOException e) {
				ILog.get().error(e.getMessage(), e);
			}
		}
		return new DownloadResult<>(DownloadResult.Status.ERROR, errors.toString());
	}

	/**
	 * Starts a background job that downloads the most current version of a given
	 * library dependency
	 *
	 * @param project      selected project
	 * @param symbolicName symbolic name of library dependency
	 * @param versionRange version range of dependency
	 */
	public void updateLibrary(final IProject project, final String symbolicName, final String versionRange) {
		final WorkspaceJob job = new WorkspaceJob(
				MessageFormat.format(Messages.LibraryManager_UpdateLibraryPackage, symbolicName, versionRange)) {

			@Override
			public IStatus runInWorkspace(final IProgressMonitor monitor) throws CoreException {
				libraryDownload(symbolicName, VersionComparator.parseVersionRange(versionRange), null, project, true,
						true, new DownloadSources(), SubMonitor.convert(monitor));
				return Status.OK_STATUS;
			}

			@Override
			public boolean belongsTo(final Object family) {
				return family == FAMILY_FORDIAC_LIBRARY;
			}
		};
		job.setRule(project);
		job.setPriority(Job.LONG);
		job.schedule();
	}

	/**
	 * Resolves transitive library dependencies of a {@link IProject project}
	 *
	 * <p>
	 * This method will remove already linked libraries if they cause conflicts or
	 * are no longer needed
	 *
	 * @param project  selected project
	 * @param manifest
	 * @throws CoreException
	 */
	public void resolveDependencies(final IProject project, final Manifest projectManifest,
			final IProgressMonitor monitor) throws OperationCanceledException, CoreException {

		if (!standardLibraryResolutionEnabled.get()) {
			return;
		}

		final LibraryManagerData libManagerData = LibraryManagerData.init();

		final Queue<String> queue = new LinkedList<>(); // symbolicNames

		final SubMonitor progress = SubMonitor.convert(monitor, Messages.LibraryManager_ResolvingLibraryDependencies,
				100);

		if (projectManifest == null) {
			return;
		}

		checkLibChanges(progress.split(4));

		if (projectManifest.getDependencies() == null) {
			return;
		}

		collectReferencedDependencies(project, libManagerData.referenced());

		findPreferred(project, libManagerData, progress.split(5));

		projectManifest.getDependencies().getRequired().forEach(req -> {
			libManagerData.dependencyNodes().put(req.getSymbolicName(),
					new DependencyNode(req.getSymbolicName(), "Project", //$NON-NLS-1$
							VersionComparator.parseVersionRange(req.getVersion())));
			queue.add(req.getSymbolicName());
		});

		buildDependencies(project, libManagerData, queue, progress.split(70));

		final List<ErrorMarkerBuilder> markerList = new LinkedList<>();

		// import valid nodes
		importDependencyNodes(project, libManagerData, projectManifest, markerList, progress.split(15));

		// Preserve existing links when the dependency graph is incomplete.
		if (queue.isEmpty()) {
			cleanupLinks(libManagerData.linked(), progress.split(2));
		} else {
			progress.worked(2);
		}

		// check if imported library links are broken
		checkLinkedLibraries(project, progress.split(1));

		if (PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
				LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, false, project)) {
			// force load explicitly defined dependencies
			final List<Required> explicitDeps = projectManifest.getDependencies().getRequired().stream()
					.filter(r -> !r.getVersion().contains("-") //$NON-NLS-1$
							&& !libManagerData.dependencyNodes().get(r.getSymbolicName()).isValid())
					.toList();
			progress.setWorkRemaining(explicitDeps.size());
			for (final Required req : explicitDeps) {
				libManagerData.linked().remove(req.getSymbolicName());
				final Version version = Version.parseVersion(req.getVersion());
				LibraryRecord lib = getLibraryRecord(stdlibraries, req.getSymbolicName(), version);
				// check if library is already downloaded
				if (lib != null) {
					importLibrary(project, lib.uri(), false, false);
					continue;
				}
				lib = getLibraryRecord(libraries, req.getSymbolicName(), version);
				if (lib != null) {
					importLibrary(project, lib.uri(), false, false);
					continue;
				}
				// download library
				libraryDownload(req.getSymbolicName(),
						new org.eclipse.osgi.service.resolver.VersionRange(version, true, version, true), null, project,
						true, false, libManagerData.sources(), progress.split(1));
			}

		} else {
			progress.worked(3);
		}

		final int maxSeverity = markerList.stream().mapToInt(ErrorMarkerBuilder::getSeverity).max().orElse(-1);
		if (maxSeverity >= IMarker.SEVERITY_ERROR) {
			FordiacMarkerHelper.updateMarkers(project, FordiacErrorMarker.LIBRARY_MARKER,
					List.of(ErrorMarkerBuilder
							.createErrorMarkerBuilder(Messages.LibraryManager_UnresolvableDependencies)
							.setType(FordiacErrorMarker.LIBRARY_MARKER)),
					true);
		}

		FordiacMarkerHelper.updateMarkers(project.getFile(MANIFEST), FordiacErrorMarker.LIBRARY_MARKER, markerList,
				true);

		TypeLibraryManager.INSTANCE.getTypeLibrary(project).refresh();
	}

	/**
	 * Checks if a given link inside the library folders is broken.
	 *
	 * <p>
	 * This method checks if the existing links are broken, creates error markers
	 * and will eventually abort the build.
	 *
	 * @param project selected project
	 * @throws CoreException
	 */
	private static void checkLinkedLibraries(final IProject project, final SubMonitor progress) throws CoreException {
		progress.setTaskName(Messages.LibraryManager_CheckLinks);
		progress.setWorkRemaining(10);
		LinkedLibrary.getAll(project, progress).filter(LinkedLibrary::hasBrokenLink).forEach(f -> {
			FordiacMarkerHelper.updateMarkers(f.getFolder(), FordiacErrorMarker.LIBRARY_MARKER,
					List.of(LibraryMarkerFactory.createBrokenLinkMarker(f)), true);
			throw new OperationCanceledException();
		});
	}

	private void buildDependencies(final IProject project, final LibraryManagerData data, final Queue<String> queue,
			final SubMonitor progress) throws OperationCanceledException {
		progress.setTaskName(Messages.LibraryManager_BuildingDependencyGraph);

		while (!queue.isEmpty()) {
			progress.setWorkRemaining(Math.max(queue.size(), 10));
			final String symbolicName = queue.poll();

			final var dnode = data.dependencyNodes().get(symbolicName);

			if (!dnode.isChanged()) {
				continue;
			}

			if (!dnode.isValid()) {
				final var rnode = data.resolveNodes().get(symbolicName);
				if (rnode != null) {
					rnode.getDependencies().keySet().forEach(symb -> {
						final var dn = data.dependencyNodes().get(symb);
						if (dn != null) {
							dn.removeCause(symbolicName);
							if (dn.isChanged()) {
								queue.add(symb);
							}
						}
					});
				}
				continue;
			}

			final Version prefVersion = Optional.ofNullable(data.linked().get(symbolicName))
					.map(LinkedLibrary::getVersion).orElse(null);
			// resolve dependency
			final var rnode = resolveDependency(project, symbolicName, dnode.getRange(), prefVersion, progress.split(1),
					data.referenced(), data.sources());

			if (data.resolveNodes().containsKey(symbolicName)) {
				final var oldRNode = data.resolveNodes().get(symbolicName);
				oldRNode.getDependencies().keySet().forEach(old -> {
					if (!rnode.getDependencies().containsKey(old)) {
						data.dependencyNodes().get(old).removeCause(symbolicName);
					}
				});
			}

			data.resolveNodes().put(symbolicName, rnode);

			// updated dependencies
			rnode.getDependencies().forEach((symb, val) -> {
				final var dn = data.dependencyNodes().computeIfAbsent(symb, _ -> new DependencyNode(symb));
				dn.putCause(symbolicName, val);
				if (dn.isChanged()) {
					queue.add(symb);
				}
			});

			if (rnode.getError() != null) {
				break;
			}
		}
	}

	private void importDependencyNodes(final IProject project, final LibraryManagerData data,
			final Manifest projectManifest, final List<ErrorMarkerBuilder> markerList, final SubMonitor progress) {
		for (final var dnode : data.dependencyNodes().values()) {
			if (dnode.isValid()) {
				final var rnode = data.resolveNodes().get(dnode.getSymbolicName());

				if (rnode == null) {
					ILog.get().warn(MessageFormat.format(Messages.LibraryManager_UnresolvedDependency,
							dnode.getSymbolicName(), project.getName()));
					continue;
				}

				if (rnode.isValid()) {
					if (rnode.requireImport(data.linked())) {
						importLibrary(project, rnode.getUri(), false, false);
					}
					if (!rnode.isReferenced()) {
						data.linked().remove(rnode.getSymbolicName());
					}
				} else {
					final var marker = LibraryMarkerFactory.createDependencyMarker(projectManifest, rnode, dnode);
					markerList.add(marker);
					ILog.get().error(marker.getMessage());
				}
			} else if (dnode.isRangeEmpty()) {
				markerList.add(LibraryMarkerFactory.createDependencyMarker(projectManifest, dnode));
			}
		}
	}

	private static void cleanupLinks(final Map<String, LinkedLibrary> linked, final SubMonitor progress)
			throws CoreException {
		progress.setTaskName(Messages.LibraryManager_RemovingUnnecessaryLinks);
		progress.setWorkRemaining(linked.size());
		final List<IFolder> links = linked.values().stream().filter(LinkedLibrary::isValid)
				.map(LinkedLibrary::getFolder).toList();
		for (final IFolder link : links) {
			link.delete(true, progress.split(1));
		}
	}

	/**
	 * Find linked/preferred versions of libraries
	 *
	 * @param project   selected project
	 * @param preferred map to fill with preferred version
	 * @param linked    set to fill with symbolic names of linked libraries
	 * @param progress  SubMonitor for progress reporting
	 */
	private static void findPreferred(final IProject project, final LibraryManagerData data, final SubMonitor progress)
			throws CoreException {
		progress.beginTask(Messages.LibraryManager_FindingPreferredLibraryVersion, 100);
		LinkedLibrary.getAll(project, progress).forEach(folder -> data.linked().put(folder.getSymbolicName(), folder));
	}

	public java.net.URI getLibraryURI(final IProject project, final String symbolicName, final Version version,
			final IProgressMonitor progress) {
		return getLibraryURI(project, symbolicName, version, new DownloadSources(), progress);
	}

	java.net.URI getLibraryURI(final IProject project, final String symbolicName, final Version version,
			final DownloadSources sources, final IProgressMonitor progress) {
		final ResolveNode node = resolveDependency(project, symbolicName, ALL_RANGE, version,
				SubMonitor.convert(progress), Collections.emptyMap(), sources);
		if (node.isValid()) {
			return node.getUri();
		}
		return null;
	}

	/**
	 * Resolves the given dependency. Will download libraries as needed.
	 *
	 * @param symbolicName name of the library
	 * @param range        version range of the dependency
	 * @param prefVersion  preferred version, can be {@code null}
	 * @param progress     SubMonitor for progress report
	 * @param sources      the library sources of the current operation
	 * @return
	 */
	private ResolveNode resolveDependency(final IProject project, final String symbolicName, final VersionRange range,
			final Version prefVersion, final SubMonitor progress, final Map<String, List<Version>> referenced,
			final DownloadSources sources) {
		final boolean usePref = prefVersion != null && range.includes(prefVersion);
		LibraryRecord rec;

		progress.setTaskName(Messages.LibraryManager_ResolvingDependency + symbolicName);
		progress.setWorkRemaining(100);

		if (isProvidedByReference(referenced, symbolicName, range)) {
			return new ResolveNode(symbolicName, prefVersion, project);
		}

		if (stdlibraries.containsKey(symbolicName)) {
			if (usePref) {
				rec = getLibraryRecord(stdlibraries, symbolicName, prefVersion);
				if (rec != null) {
					return new ResolveNode(rec);
				}
			}
			rec = getLibraryRecord(stdlibraries, symbolicName, range);
			if (rec != null) {
				return new ResolveNode(rec);
			}
			return new ResolveNode(symbolicName, Messages.ErrorMarkerStandardLibNotAvailable);
		}
		if (usePref) {
			rec = getLibraryRecord(libraries, symbolicName, prefVersion);
			if (rec != null) {
				return new ResolveNode(rec);
			}
		} else {
			rec = getLibraryRecord(libraries, symbolicName, range);
			if (rec != null) {
				return new ResolveNode(rec);
			}
		}
		progress.worked(5);

		final DownloadResult<java.net.URI> dlResult = libraryDownload(symbolicName, range, prefVersion, project, false,
				false, sources, progress.split(95));

		if (dlResult.status() == DownloadResult.Status.OK) {
			rec = getLibraryRecord(libraries, symbolicName, dlResult.result());
			if (rec != null) {
				return new ResolveNode(rec);
			}
		} else {
			ILog.get().warn(dlResult.message());
		}

		if (usePref) {
			rec = getLibraryRecord(libraries, symbolicName, range);
			if (rec != null) {
				return new ResolveNode(rec);
			}
		}

		return new ResolveNode(symbolicName, Messages.ErrorMarkerLibNotAvailable + dlResult.message());
	}

	private static boolean isProvidedByReference(final Map<String, List<Version>> referenced, final String symbolicName,
			final VersionRange versionRange) {
		return referenced.getOrDefault(symbolicName, Collections.emptyList()).stream().anyMatch(versionRange::includes);

	}

	/**
	 * Collect provided libraries from referenced projects
	 *
	 */
	private static void collectReferencedDependencies(final IProject project,
			final Map<String, List<Version>> referenced) throws CoreException {
		final IProject[] projects = project.getReferencedProjects();

		for (final IProject refProject : projects) {
			if (!refProject.isAccessible()) {
				continue;
			}
			final Manifest manifest = ManifestHelper.getContainerManifest(refProject);
			final String symbolicName = ManifestHelper.getSymbolicName(manifest, refProject.getName());
			final Version version = ManifestHelper.getVersion(manifest, Version.emptyVersion);
			referenced.computeIfAbsent(symbolicName, _ -> new ArrayList<>()).add(version);
		}

	}

	private static List<LibraryRecord> getLibraryRecords(final Map<String, List<LibraryRecord>> libs,
			final String symbolicName) {
		synchronized (libs) {
			return List.copyOf(libs.getOrDefault(symbolicName, Collections.emptyList()));
		}
	}

	/**
	 * Search for existing library based on symbolic name and version
	 *
	 * @param libs         library map to search
	 * @param symbolicName symbolic name
	 * @param version      specific version
	 * @return library record if found, otherwise {@code null}
	 */
	private static LibraryRecord getLibraryRecord(final Map<String, List<LibraryRecord>> libs,
			final String symbolicName, final Version version) {
		return getLibraryRecords(libs, symbolicName).stream()
				.filter(l -> l.version().equals(version)).findFirst().orElse(null);
	}

	/**
	 * Search for existing library based on symbolic name and version range
	 *
	 * @param libs         library map to search
	 * @param symbolicName symbolic name
	 * @param range        version range
	 * @return library record if found, otherwise {@code null}
	 */
	private static LibraryRecord getLibraryRecord(final Map<String, List<LibraryRecord>> libs,
			final String symbolicName, final VersionRange range) {
		return getLibraryRecords(libs, symbolicName).stream()
				.filter(l -> range.includes(l.version())).sorted((o1, o2) -> o2.version().compareTo(o1.version()))
				.findFirst().orElse(null);
	}

	/**
	 * Search for existing library based on symbolic name and folder URI
	 *
	 * @param libs         library map to search
	 * @param symbolicName symbolic name
	 * @param uri          URI of the library folder
	 * @return library record if found, otherwise {@code null}
	 */
	private static LibraryRecord getLibraryRecord(final Map<String, List<LibraryRecord>> libs,
			final String symbolicName, final java.net.URI uri) {
		return getLibraryRecords(libs, symbolicName).stream().filter(l -> l.uri().equals(uri))
				.sorted((o1, o2) -> o2.version().compareTo(o1.version())).findFirst().orElse(null);
	}

	private static Path getStandardLibPath() {
		// go why a java file to handle any special characters in the installation
		// location URL
		final File installLocationFile = new File(Platform.getInstallLocation().getURL().getPath());
		final Path fordiacInstallPath = installLocationFile.toPath();
		return fordiacInstallPath.resolve(TypeLibraryTags.TYPE_LIBRARY);
	}

	private static boolean isUpdateProvisioningJob(final Job job) {
		return job instanceof IProfileChangeJob && UPDATE_JOB_NAME.equals(job.getName());
	}

}
