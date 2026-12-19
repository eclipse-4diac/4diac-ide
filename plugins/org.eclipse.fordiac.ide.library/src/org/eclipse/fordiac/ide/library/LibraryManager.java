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
 *   Andrii Kozhushko - move the library archive handling into LibraryArchiveInstaller
 *   Andrii Kozhushko - apply library changes exactly as requested
 *******************************************************************************/
package org.eclipse.fordiac.ide.library;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.DirectoryStream.Filter;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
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
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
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
import org.eclipse.fordiac.ide.library.internal.ArchiveLocks;
import org.eclipse.fordiac.ide.library.internal.LibraryFolders;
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
	public static final String MANIFEST = "MANIFEST.MF"; //$NON-NLS-1$
	public static final String DOWNLOADER_EXTENSION = "org.eclipse.fordiac.ide.library.LibraryPackageDownloader"; //$NON-NLS-1$

	private final java.net.URI workspaceLibraryURI = java.net.URI.create("WORKSPACE_LOC/" + EXTRACTED_LIB_DIRECTORY); //$NON-NLS-1$

	private final Path workspacePath = ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toPath();
	private final Path libraryPath = workspacePath.resolve(EXTRACTED_LIB_DIRECTORY);
	private final Path archivePath = workspacePath.resolve(PACKAGE_DOWNLOAD_DIRECTORY);
	private final LibraryArchiveInstaller archiveInstaller = new LibraryArchiveInstaller(libraryPath,
			(source, target) -> Files.move(source, target));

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
		final Manifest manifest = readLibraryManifest(path);
		if (manifest != null) {
			final LibraryRecord record = newRecord(manifest, path, baseUri);
			map.computeIfAbsent(record.symbolicName(), _ -> new ArrayList<>()).add(record);
		}
	}

	/**
	 * The identity a downloaded archive has to have: the library and version that
	 * was requested.
	 */
	private record ExpectedLibrary(String symbolicName, Version version, Map<String, VersionRange> dependencies) {

		void check(final Manifest staged, final LibraryRecord actual, final Path downloads) throws IOException {
			if (!symbolicName.equals(actual.symbolicName()) || !version.equals(actual.version())) {
				throw new IOException(MessageFormat.format(Messages.LibraryManager_UnexpectedArchive,
						actual.symbolicName(), actual.version(), symbolicName, version));
			}
			final String mismatch = dependenciesMismatch(dependencies, requiredLibraries(staged), actual);
			if (mismatch != null) {
				// the plan can rest on a manifest that was read before the source changed
				deleteCachedManifests(downloads.resolve(symbolicName + "-" + version)); //$NON-NLS-1$
				throw new IOException(mismatch);
			}
		}
	}

	/**
	 * Deletes the manifests the online library catalogue keeps for a library
	 * version, so that the next lookup reads them from the sources again.
	 *
	 * @param folder the download folder of the library version
	 */
	private static void deleteCachedManifests(final Path folder) {
		if (!Files.isDirectory(folder)) {
			return;
		}
		try (var manifests = Files.newDirectoryStream(folder, "MANIFEST-*.MF")) { //$NON-NLS-1$
			for (final Path manifest : manifests) {
				Files.delete(manifest);
			}
		} catch (final IOException e) {
			ILog.get().warn("Cannot delete the cached manifests in " + folder, e); //$NON-NLS-1$
		}
	}

	/**
	 * The libraries a manifest requires, with the version ranges as the catalogue
	 * of the Manage Libraries wizard reads them.
	 *
	 * @return the required libraries by symbolic name, without the requirements
	 *         that have no symbolic name, or {@code null} if there is no manifest
	 *         or a requirement has no valid version range
	 */
	private static Map<String, VersionRange> requiredLibraries(final Manifest manifest) {
		if (manifest == null) {
			return null;
		}
		final Map<String, VersionRange> required = new TreeMap<>();
		if (manifest.getDependencies() != null) {
			for (final Required requirement : manifest.getDependencies().getRequired()) {
				if (!namesLibrary(requirement.getSymbolicName())) {
					continue;
				}
				try {
					required.put(requirement.getSymbolicName(),
							VersionComparator.parseVersionRange(requirement.getVersion()));
				} catch (final IllegalArgumentException e) {
					return null;
				}
			}
		}
		return required;
	}

	private static boolean namesLibrary(final String symbolicName) {
		return symbolicName != null && !symbolicName.isBlank();
	}

	/**
	 * Compares the dependencies of a library with the ones of the plan.
	 *
	 * @param planned the dependencies of the plan, or {@code null} if they are not
	 *                checked
	 * @param actual  the dependencies the library declares, or {@code null} if they
	 *                cannot be read
	 * @return the message that describes the difference, or {@code null} if there
	 *         is none
	 */
	private static String dependenciesMismatch(final Map<String, VersionRange> planned,
			final Map<String, VersionRange> actual, final LibraryRecord library) {
		if (planned == null) {
			return null;
		}
		final Map<String, VersionRange> named = new HashMap<>(planned);
		named.keySet().removeIf(name -> !namesLibrary(name));
		if (named.equals(actual)) {
			return null;
		}
		return MessageFormat.format(Messages.LibraryManager_UnexpectedDependencies, library.symbolicName(),
				library.version(), describe(actual), describe(named));
	}

	private static String describe(final Map<String, VersionRange> dependencies) {
		if (dependencies == null) {
			return "?"; //$NON-NLS-1$
		}
		if (dependencies.isEmpty()) {
			return Messages.LibraryManager_NoDependencies;
		}
		return new TreeMap<>(dependencies).entrySet().stream()
				.map(entry -> entry.getKey() + " " + VersionComparator.formatVersionRange(entry.getValue())) //$NON-NLS-1$
				.collect(Collectors.joining(", ")); //$NON-NLS-1$
	}

	/**
	 * Checks that the folder of the record does not hold another library or
	 * version: its content would be replaced, although other projects can link it.
	 *
	 * @throws IOException if the folder holds another library or version
	 */
	private void checkNotReplacingAnother(final LibraryRecord record) throws IOException {
		for (final List<LibraryRecord> installedLibraries : libraries.values()) {
			for (final LibraryRecord installed : installedLibraries) {
				// a folder that was deleted can still be listed, it holds nothing to replace
				if (Files.isDirectory(installed.path()) && LibraryFolders.isSameFolder(installed.path(), record.path())
						&& !(installed.symbolicName().equals(record.symbolicName())
								&& installed.version().equals(record.version()))) {
					throw new IOException(MessageFormat.format(Messages.LibraryManager_ArchiveReplacesLibrary,
							installed.symbolicName(), installed.version(), record.path().getFileName(),
							record.symbolicName(), record.version()));
				}
			}
		}
	}

	private static LibraryRecord newRecord(final Manifest manifest, final Path path, final java.net.URI baseUri) {
		return new LibraryRecord(manifest.getProduct().getSymbolicName(), manifest.getProduct().getName(),
				manifest.getProduct().getVersionInfo().getVersion(), manifest.getProduct().getComment(), path,
				URIUtil.append(baseUri, path.getFileName().toString()));
	}

	/**
	 * Read the manifest of a library folder. The library map and the extraction of
	 * an archive use this rule.
	 *
	 * @param folder the library folder
	 * @return the manifest, or {@code null} if the folder has no manifest or it
	 *         does not describe a library with a symbolic name
	 * @throws IOException if the folder cannot be read
	 */
	static Manifest readLibraryManifest(final Path folder) throws IOException {
		try (var folderStream = Files.newDirectoryStream(folder, MANIFEST)) {
			final Iterator<Path> it = folderStream.iterator();
			if (it.hasNext()) {
				final Manifest manifest = ManifestHelper.getManifest(it.next());
				if (manifest != null && ManifestHelper.isLibrary(manifest) && manifest.getProduct() != null
						&& manifest.getProduct().getSymbolicName() != null) {
					return manifest;
				}
			}
		}
		return null;
	}

	/**
	 * Read the manifest of a library folder that can be imported into a project:
	 * the folder has a {@link #LIB_TYPELIB_FOLDER_NAME} folder and a
	 * {@link #MANIFEST}. The import and the extraction of an archive use this rule.
	 *
	 * @param folder the library folder
	 * @return the manifest, or {@code null} if the folder cannot be imported
	 */
	static Manifest readImportableManifest(final Path folder) {
		if (!Files.isDirectory(folder) || Files.notExists(folder.resolve(LIB_TYPELIB_FOLDER_NAME))) {
			return null;
		}
		return ManifestHelper.getFolderManifest(folder);
	}

	/**
	 * Refresh the cached library at the given path from its current file system state.
	 *
	 * @param path path of the library folder
	 * @throws IOException if an I/O error occurs
	 */
	private void refreshLibrary(final Path path) throws IOException {
		synchronized (libraries) {
			removeLibrary(path);
			if (Files.isDirectory(path)) {
				addLibrary(libraries, path, workspaceLibraryURI);
			}
		}
	}

	/**
	 * Remove the cached library at the given path. The caller holds the lock of the
	 * library map.
	 */
	private void removeLibrary(final Path path) {
		libraries.values().forEach(records -> records.removeIf(record -> record.path().equals(path)));
		libraries.values().removeIf(List::isEmpty);
	}

	/**
	 * Extract library archive into the {@link #EXTRACTED_LIB_DIRECTORY} folder
	 *
	 * <p>
	 * The archive has to contain one library folder with a
	 * {@link #LIB_TYPELIB_FOLDER_NAME} folder and a valid {@link #MANIFEST}. An
	 * installed library in the same folder is only replaced by a complete library
	 * of the same name and version, it stays as it was if the extraction or the
	 * replacement of the folder fails. An archive whose folder holds another
	 * installed library or version is rejected: projects can link that folder. An
	 * archive with more than 100000 entries, or with more than 4 GiB of content
	 * (the system properties
	 * {@code org.eclipse.fordiac.ide.library.maxExtractedEntries} and
	 * {@code org.eclipse.fordiac.ide.library.maxExtractedBytes} set other limits),
	 * is rejected like a damaged archive.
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
	 * @throws IOException if an I/O error occurs or the folder of the archive holds
	 *                     another installed library or version
	 */
	public java.net.URI extractLibrary(final Path path, final IProject project, final boolean autoImport,
			final boolean resolve) throws IOException {
		return finishExtraction(installArchive(path, null), project, autoImport, resolve);
	}

	/**
	 * Extract and check the archive and replace the installed library folder by it.
	 * The folder of another installed library or version is not replaced. Imports
	 * nothing, so that it can be done while the lock of the archive is held, see
	 * {@link ArchiveLocks}.
	 *
	 * @param expected the library and version the archive has to contain, or
	 *                 {@code null} if any library is accepted. An archive of
	 *                 another library or version is rejected before the library
	 *                 folder is changed.
	 * @return {@link java.net.URI} of the extracted library folder
	 * @throws IOException if an I/O error occurs, the archive is not the expected
	 *                     library, or its folder holds another installed library or
	 *                     version
	 */
	private java.net.URI installArchive(final Path path, final ExpectedLibrary expected) throws IOException {
		if (path == null) {
			throw new FileNotFoundException("Archive path not provided"); //$NON-NLS-1$
		}

		final Path archive = path.toRealPath();

		if (!Files.isRegularFile(archive)) {
			throw new FileNotFoundException("Archive file does not exist: " + archive); //$NON-NLS-1$
		}

		ILog.get().info("Extracting library at " + archive); //$NON-NLS-1$
		final String folderName;
		// the archive is extracted and checked without holding the lock of the
		// libraries
		try (LibraryArchiveInstaller.StagedLibrary staged = archiveInstaller.extract(archive)) {
			folderName = staged.folderName();
			final Path installedFolder = libraryPath.resolve(folderName);
			// The record is made from the checked manifest before the swap, so the update
			// of the map
			// after the swap reads no file and cannot fail. File system notifications may
			// arrive after
			// the dependency is resolved.
			final LibraryRecord record = newRecord(staged.manifest(), installedFolder, workspaceLibraryURI);
			if (expected != null) {
				expected.check(staged.manifest(), record, archivePath);
			}
			final Path backup;
			synchronized (libraries) {
				checkNotReplacingAnother(record);
				backup = archiveInstaller.replaceFolder(staged.folder(), installedFolder);
				removeLibrary(installedFolder);
				libraries.computeIfAbsent(record.symbolicName(), _ -> new ArrayList<>()).add(record);
			}
			if (backup != null) { // deleted without holding the lock
				LibraryArchiveInstaller.deleteQuietly(backup);
			}
		}
		return URIUtil.append(workspaceLibraryURI, folderName);
	}

	private java.net.URI finishExtraction(final java.net.URI importURI, final IProject project,
			final boolean autoImport, final boolean resolve) {
		checkLibChanges(SubMonitor.convert(null));

		if (autoImport && project != null) {
			// Parent's name because we want package-version name when importing
			importLibrary(project, importURI, true, resolve);
		}
		return importURI;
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
		return importLibrary(project, uri, update, resolve, _ -> {
		});
	}

	/**
	 * Imports a library as
	 * {@link #importLibrary(IProject, java.net.URI, boolean, boolean)} does, and
	 * also hands a failure of the link creation to the caller.
	 */
	boolean importLibrary(final IProject project, final java.net.URI uri, final boolean update, final boolean resolve,
			final java.util.function.Consumer<Exception> linkFailure) {
		boolean imported = false;

		ILog.get().info("Importing library at " + uri + " into project " + project.getName() + " (update=" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				+ update + ", resolve=" + resolve + ")"); //$NON-NLS-1$ //$NON-NLS-2$

		checkLibChanges(SubMonitor.convert(null));
		final Manifest libManifest = getImportableLibraryManifest(project, uri);
		if (libManifest == null) {
			return false;
		}
		final Manifest projManifest = ManifestHelper.getOrCreateProjectManifest(project);
		if (projManifest == null) {
			return false;
		}
		final IFolder libDirectory = linkFolder(project, uri, libManifest.getProduct().getSymbolicName());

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
			linkFailure.accept(e);
		}

		return imported;
	}

	/**
	 * Checks the conditions {@link #importLibrary} has on the library folder and
	 * the project, without changing anything: the library folder exists, has a type
	 * folder and a readable manifest, and the project has the 4diac nature, without
	 * which the import is refused. An error while creating the link cannot be
	 * excluded.
	 *
	 * @param project target project
	 * @param uri     URI of the library folder
	 *
	 * @return {@code true}, if the library folder can be imported
	 */
	boolean isImportable(final IProject project, final java.net.URI uri) {
		try {
			return getImportableLibraryManifest(project, uri) != null && ManifestHelper.isFordiacProject(project);
		} catch (final RuntimeException e) {
			ILog.get().error("Cannot check library at " + uri, e); //$NON-NLS-1$
			return false;
		}
	}

	/**
	 * Reads the manifest of a library folder that can be imported.
	 *
	 * @return the manifest, or {@code null} if the folder is missing, has no type
	 *         folder, has no readable manifest or the manifest has no product with
	 *         a symbolic name
	 */
	private Manifest getImportableLibraryManifest(final IProject project, final java.net.URI uri) {
		final java.net.URI resolvedUri = project.getPathVariableManager().resolveURI(uri);
		final Manifest manifest = readImportableManifest(Paths.get(resolvedUri));
		if (manifest == null || manifest.getProduct() == null || manifest.getProduct().getSymbolicName() == null) {
			return null;
		}
		return manifest;
	}

	/**
	 * The folder of a {@link IProject} a library is linked into: the folder of the
	 * standard libraries for a library of the distribution, otherwise the folder of
	 * the external libraries. The folder is the same for every version of the
	 * library, so linking another version replaces the link of the linked one.
	 *
	 * @param project      target project
	 * @param uri          URI of the library folder
	 * @param symbolicName symbolic name of the library
	 *
	 * @return the folder, which may not exist
	 */
	IFolder linkFolder(final IProject project, final java.net.URI uri, final String symbolicName) {
		return project.getFolder(
				uri.getPath().startsWith(standardLibraryUri.getPath()) ? TypeLibraryTags.STANDARD_LIB_FOLDER_NAME
						: TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME)
				.getFolder(symbolicName);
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
	 * Uses the active {@link ILibraryPackageDownloader downloaders} of all library
	 * sources (see {@link LibraryPackageDownloaderProvider}) to download specified
	 * library. Will download the latest version if versionRange is {@code null} or
	 * empty.
	 *
	 * <p>
	 * The archive is downloaded and extracted while holding the lock of the library
	 * name, so that the catalogue does not use the same archive file at that time.
	 *
	 * <p>
	 * See {@link ILibraryPackageDownloader#downloadLibrary} for more info
	 *
	 * @param symbolicName           symbolic name of library
	 * @param versionRange           version range of library
	 * @param preferred              preferred version of library (ignored if
	 *                               {@code null} or outside version range)
	 * @param project                project to import the library into after
	 *                               extracting (irrelevant if {@code autoImport} is
	 *                               false)
	 * @param autoImport             if library should be automatically imported
	 *                               into project
	 * @param resolve                define if dependencies should get resolved on
	 *                               import (irrelevant if {@code autoImport} is
	 *                               false)
	 * @param firstListingSourceOnly if {@code true}, the first source that lists a
	 *                               version in the range is the only one that is
	 *                               used: if its download or extraction fails, the
	 *                               result is an error and no later source is
	 *                               tried. Sources that do not list such a version
	 *                               are skipped. If {@code false}, a failing source
	 *                               is followed by the next one. If the range is a
	 *                               single preferred version, an archive of another
	 *                               library or version is rejected before the
	 *                               library folder is changed.
	 * @param downloadSources        the library sources of the current operation
	 * @param progress               SubMonitor for progress report
	 * @return {@link java.net.URI} of the extracted library folder encapsulated in
	 *         a {@link DownloadResult}
	 */
	private DownloadResult<java.net.URI> libraryDownload(final String symbolicName, final VersionRange versionRange,
			final Version preferred, final IProject project, final boolean autoImport, final boolean resolve,
			final boolean firstListingSourceOnly, final Map<String, VersionRange> plannedDependencies,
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
		// the archive of an explicitly requested version has to contain this version
		final ExpectedLibrary expected = firstListingSourceOnly && pref != null
				? new ExpectedLibrary(symbolicName, pref, plannedDependencies)
				: null;
		progress.setWorkRemaining(downloaders.size());
		for (final var downloader : downloaders) {
			final SubMonitor step = progress.split(1);
			if (firstListingSourceOnly) {
				step.setWorkRemaining(2);
				if (!listsVersion(downloader, symbolicName, range, step.split(1))) {
					continue;
				}
			}
			try {
				final java.net.URI installed;
				try (ArchiveLocks.Held archive = ArchiveLocks.lock(symbolicName, step)) {
					dlResult = downloader.downloadLibrary(symbolicName, range, pref, step);
					installed = dlResult.status() == DownloadResult.Status.OK
							? installArchive(dlResult.result(), expected)
							: null;
				}
				if (installed != null) {
					// the import is done without holding the lock
					return new DownloadResult<>(finishExtraction(installed, project, autoImport, resolve));
				}
				// ignore NO_CONFIG
				if (dlResult.status() == DownloadResult.Status.NOT_FOUND
						|| dlResult.status() == DownloadResult.Status.CONFIG_ERROR
						|| dlResult.status() == DownloadResult.Status.ERROR || firstListingSourceOnly) {
					appendSourceError(errors, downloader, symbolicName, dlResult.message());
				}
			} catch (final IOException e) {
				ILog.get().error(e.getMessage(), e);
				if (firstListingSourceOnly) {
					appendSourceError(errors, downloader, symbolicName, e.getMessage());
				}
			}
			if (firstListingSourceOnly) {
				// this source lists the version, so no later source may replace it
				break;
			}
		}
		return new DownloadResult<>(DownloadResult.Status.ERROR, errors.toString());
	}

	/**
	 * Checks if a source lists a version in the range. A source that cannot be
	 * asked does not list anything.
	 *
	 * <p>
	 * The versions are those of
	 * {@link ILibraryPackageDownloader#availableVersions}, while the catalogue of
	 * the Manage Libraries wizard offers the versions of
	 * {@link ILibraryPackageDownloader#availableLibrariesAndVersions}. If a
	 * downloader returns different lists, the first source that lists a version
	 * here can be another one than the source the catalogue took it from. The
	 * dependencies the plan showed are therefore compared with the ones of the
	 * archive that is downloaded, see {@link ExpectedLibrary}.
	 */
	private static boolean listsVersion(final ILibraryPackageDownloader downloader, final String symbolicName,
			final VersionRange range, final IProgressMonitor monitor) {
		final DownloadResult<List<String>> versions = downloader.availableVersions(symbolicName, monitor);
		return versions.status() == DownloadResult.Status.OK && versions.result() != null
				&& versions.result().stream().anyMatch(version -> isIncluded(range, version));
	}

	private static boolean isIncluded(final VersionRange range, final String version) {
		try {
			return VersionComparator.contains(range, version);
		} catch (final IllegalArgumentException e) {
			return false;
		}
	}

	private static void appendSourceError(final StringBuilder errors, final ILibraryPackageDownloader downloader,
			final String symbolicName, final String message) {
		errors.append(" | "); //$NON-NLS-1$
		errors.append(downloader.getName());
		errors.append(": "); //$NON-NLS-1$
		errors.append(symbolicName);
		errors.append(" "); //$NON-NLS-1$
		errors.append(message);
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
						true, false, null, new DownloadSources(), SubMonitor.convert(monitor));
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
						true, false, false, null, libManagerData.sources(), progress.split(1));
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
			final var rnode = resolveDependency(project, symbolicName, dnode.getRange(), prefVersion, false, null,
					progress.split(1), data.referenced(), data.sources());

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
		final ResolveNode node = resolveRequestedVersion(project, symbolicName, version, sources, null, progress);
		if (node.isValid()) {
			return node.getUri();
		}
		return null;
	}

	/**
	 * Resolves the requested version of a library, see
	 * {@link #getLibraryURI(IProject, String, Version, IProgressMonitor)}.
	 *
	 * @param version             the requested version
	 * @param plannedDependencies the dependencies the plan showed for the version,
	 *                            or {@code null} if they are not checked. The
	 *                            version is only resolved if the installed library
	 *                            or the downloaded archive declares these
	 *                            dependencies.
	 * @return the resolved library. If it is not valid, its error is the reason why
	 *         a source could not provide the version, or empty if no source offers
	 *         it
	 */
	ResolveNode resolveRequestedVersion(final IProject project, final String symbolicName, final Version version,
			final DownloadSources sources, final Map<String, VersionRange> plannedDependencies,
			final IProgressMonitor progress) {
		// A requested version must not be replaced by another one, neither by a
		// download nor by a version that is already in the library folder: both the
		// lookup and the download are restricted to this version, and an archive that
		// does not contain it is rejected before the library folder is changed.
		final VersionRange range = version != null
				? new VersionRange(VersionRange.LEFT_CLOSED, version, version, VersionRange.RIGHT_CLOSED)
				: ALL_RANGE;
		return resolveDependency(project, symbolicName, range, version, version != null, plannedDependencies,
				SubMonitor.convert(progress), Collections.emptyMap(), sources);
	}

	/**
	 * Resolves the given dependency. Will download libraries as needed.
	 *
	 * @param symbolicName        name of the library
	 * @param range               version range of the dependency
	 * @param prefVersion         preferred version, can be {@code null}
	 * @param exactVersion        {@code true} if the range is a single version that
	 *                            was requested explicitly: only the first library
	 *                            source that lists it is used to download it, see
	 *                            {@link #libraryDownload}
	 * @param plannedDependencies the dependencies the plan showed for an exactly
	 *                            requested version, or {@code null} if they are not
	 *                            checked
	 * @param progress            SubMonitor for progress report
	 * @param sources             the library sources of the current operation
	 * @return
	 */
	private ResolveNode resolveDependency(final IProject project, final String symbolicName, final VersionRange range,
			final Version prefVersion, final boolean exactVersion, final Map<String, VersionRange> plannedDependencies,
			final SubMonitor progress, final Map<String, List<Version>> referenced, final DownloadSources sources) {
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
			// a bundled library is not downloaded: there is no cause to report
			return new ResolveNode(symbolicName, exactVersion ? "" : Messages.ErrorMarkerStandardLibNotAvailable); //$NON-NLS-1$
		}
		if (usePref) {
			rec = getLibraryRecord(libraries, symbolicName, prefVersion);
			if (rec != null) {
				return installedNode(rec, plannedDependencies);
			}
		} else {
			rec = getLibraryRecord(libraries, symbolicName, range);
			if (rec != null) {
				return new ResolveNode(rec);
			}
		}
		progress.worked(5);

		final DownloadResult<java.net.URI> dlResult = libraryDownload(symbolicName, range, prefVersion, project, false,
				false, exactVersion, plannedDependencies, sources, progress.split(95));

		if (dlResult.status() == DownloadResult.Status.OK) {
			rec = getLibraryRecord(libraries, symbolicName, dlResult.result());
			// another install can have replaced the folder after the check of the archive
			if (rec != null && (!exactVersion || rec.version().equals(prefVersion))) {
				return installedNode(rec, plannedDependencies);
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

		// the error of a requested version is the cause only, it is not a marker text
		return new ResolveNode(symbolicName,
				exactVersion ? dlResult.message() : Messages.ErrorMarkerLibNotAvailable + dlResult.message());
	}

	/**
	 * The node of an installed library. If dependencies are planned, the library
	 * has to declare them: the library folder can have changed since the plan was
	 * made.
	 */
	private static ResolveNode installedNode(final LibraryRecord rec, final Map<String, VersionRange> planned) {
		final String mismatch = dependenciesMismatch(planned,
				requiredLibraries(ManifestHelper.getFolderManifest(rec.path())), rec);
		return mismatch == null ? new ResolveNode(rec) : new ResolveNode(rec.symbolicName(), mismatch);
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
