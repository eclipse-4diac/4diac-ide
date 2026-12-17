/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH, Osoft e.U., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Mario Kastner - initial API and implementation and/or initial documentation
 *   Michael Oberlehner - use the shared downloader lookup
 *   Michael Oberlehner - keep the libraries of all sources in the catalogue
 *   Michael Oberlehner - reuse the library sources of another catalogue
 *   Andrii Kozhushko - read the manifest from the archive if a source offers none
 *   Andrii Kozhushko - do not offer versions without a valid manifest
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.provider;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ProjectScope;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryPackageId;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.AbstractLibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.internal.ArchiveEntryNames;
import org.eclipse.fordiac.ide.library.internal.ArchiveLocks;
import org.eclipse.fordiac.ide.library.internal.ReceivedBytes;
import org.eclipse.fordiac.ide.library.internal.SourceIdentities;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.library.Required;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.preferences.LibraryPreferenceConstants;
import org.eclipse.fordiac.ide.model.preferences.PreferenceProvider;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

public class OnlineLibraryProvider extends AbstractLibraryProvider {

	private static final String MACOS_METADATA_FOLDER = "__MACOSX"; //$NON-NLS-1$
	private static final String CACHED_MANIFEST_PREFIX = "MANIFEST-"; //$NON-NLS-1$
	private static final String CACHED_MANIFEST_SUFFIX = ".MF"; //$NON-NLS-1$
	/**
	 * the part of the identity of the source in the name of its cached manifest, in
	 * hexadecimal digits
	 */
	private static final int CACHED_MANIFEST_KEY_LENGTH = 32;

	/**
	 * The signatures a ZIP archive can start with, read as little-endian int: a
	 * local file header (PK\3\4) and the markers of a spanned or split archive
	 * (PK\7\8, PK00). The end of central directory record of an empty archive is
	 * checked before, see {@link #END_RECORD_SIGNATURE}.
	 */
	private static final Set<Integer> ZIP_START_SIGNATURES = Set.of(Integer.valueOf(0x04034b50),
			Integer.valueOf(0x08074b50), Integer.valueOf(0x30304b50));

	/**
	 * The signature of the end of central directory record, read as little-endian
	 * int
	 */
	private static final int END_RECORD_SIGNATURE = 0x06054b50;

	/**
	 * The end of central directory record with the longest comment: 22 bytes and up
	 * to 65535 bytes of comment
	 */
	private static final int END_RECORD_SEARCH_BYTES = 22 + 0xFFFF;

	/** The length of the end of central directory record without its comment */
	private static final int END_RECORD_BYTES = 22;

	/**
	 * The number of entries in the end of central directory record of an archive
	 * with more entries than the record can count (ZIP64)
	 */
	private static final int ZIP64_ENTRY_COUNT = 0xFFFF;

	/**
	 * The most entries of an archive that are read to find its manifest. The whole
	 * archive is read, as a second manifest anywhere makes it ambiguous; this and
	 * {@link #MAX_INFLATED_BYTES} limit the effort a small archive can cause. An
	 * archive above the limits is not read and its version is not offered.
	 *
	 * <p>
	 * The limits only bound the reading of the manifest for the catalogue.
	 */
	private static final int MAX_ARCHIVE_ENTRIES = 50_000;

	/**
	 * The most uncompressed bytes of an archive that are read to find its manifest
	 */
	private static final long MAX_INFLATED_BYTES = 256L * 1024 * 1024;

	private static final int BYTES_PER_MIB = 1024 * 1024;
	private static final int COPY_BUFFER_BYTES = 8192;

	/** The most problems of archives that are remembered */
	private static final int MAX_ARCHIVE_PROBLEMS = 1000;

	/**
	 * The problems with the content of an archive, as reported by
	 * {@link ArchiveContentException}, by source, library and version: such an
	 * archive is not downloaded again in this session. The source is identified by
	 * {@link SourceIdentities}, not by its name. The version is not offered, but
	 * each refresh asks the source for its manifest first, so the version is
	 * offered again as soon as the source offers one.
	 *
	 * <p>
	 * Not remembered are a failed download, a downloaded file that is no ZIP
	 * archive and errors while reading the archive file. An archive above the size
	 * limit of the downloads and a manifest above the metadata limit are
	 * remembered: the limits are settings of the session. At most
	 * {@value #MAX_ARCHIVE_PROBLEMS} problems are remembered, the one that was not
	 * used for the longest time is forgotten first, and the archive is downloaded
	 * again if it is needed again.
	 */
	private static final Map<String, String> ARCHIVE_PROBLEMS = Collections.synchronizedMap(new RecentProblems());

	/**
	 * The manifests of one library version are downloaded, read and moved into the
	 * cache of the source one at a time: sources may store a downloaded manifest at
	 * the same place. One lock serves several library versions.
	 */
	private static final Object[] MANIFEST_LOCKS = new Object[64];

	static {
		Arrays.setAll(MANIFEST_LOCKS, _ -> new Object());
	}

	private final AtomicReference<Map<String, List<LibraryDescriptor>>> availableLibs = new AtomicReference<>(Map.of());
	private final LibraryPackageDownloaderProvider downloaderProvider;
	private final IProject project;
	private final OnlineLibraryProvider sharedSources;
	// the library sources of the last refresh, guarded by this
	private LibraryPackageDownloaderProvider.Result lastSources;

	public OnlineLibraryProvider() {
		this(new LibraryPackageDownloaderProvider());
	}

	public OnlineLibraryProvider(final LibraryPackageDownloaderProvider downloaderProvider) {
		this(downloaderProvider, null);
	}

	/**
	 * @param downloaderProvider looks up the library sources
	 * @param project            project whose library preferences apply, or
	 *                           {@code null} for the workspace preferences
	 */
	public OnlineLibraryProvider(final LibraryPackageDownloaderProvider downloaderProvider, final IProject project) {
		this.downloaderProvider = Objects.requireNonNull(downloaderProvider);
		this.project = project;
		this.sharedSources = null;
	}

	/**
	 * Creates a catalogue that reuses the library sources of another catalogue.
	 *
	 * <p>
	 * A refresh uses the downloaders of the last refresh of the other catalogue
	 * and waits for a refresh of it that is still running. As a downloader keeps
	 * the catalogue it has loaded, the catalogues of the sources are not loaded
	 * again. Catalogues sharing a downloader load its catalogue and its manifests
	 * one at a time. If the other catalogue has not been refreshed yet, the
	 * sources are looked up as the other catalogue would look them up.
	 *
	 * @param sharedSources the catalogue whose library sources are reused
	 */
	public OnlineLibraryProvider(final OnlineLibraryProvider sharedSources) {
		this(sharedSources, null);
	}

	/**
	 * Creates a catalogue that reuses the library sources of another catalogue, see
	 * {@link #OnlineLibraryProvider(OnlineLibraryProvider)}.
	 *
	 * @param sharedSources the catalogue whose library sources are reused
	 * @param project       project whose library preferences apply, or {@code null}
	 *                      for the workspace preferences
	 */
	public OnlineLibraryProvider(final OnlineLibraryProvider sharedSources, final IProject project) {
		this.downloaderProvider = Objects.requireNonNull(sharedSources).downloaderProvider;
		this.sharedSources = sharedSources;
		this.project = project;
	}

	@Override
	public synchronized IStatus refresh(final IProgressMonitor monitor, final boolean fetchDependencies) {
		final Map<String, List<LibraryDescriptor>> refreshedLibs = new HashMap<>();
		// the library versions described by a source: a later source does not describe
		// them again
		final Set<String> claimed = new HashSet<>();
		final MultiStatus status = new MultiStatus(PLUGIN_ID, IStatus.OK, "Download versions status"); //$NON-NLS-1$
		boolean sourceConfigured = false;
		final var sources = lookUpSources();
		lastSources = sources;
		status.merge(sources.status());
		// a project can only switch off what the workspace setting enables
		final boolean readArchives = isReadingArchives(null) && (project == null || isReadingArchives(project));

		for (final ILibraryPackageDownloader downloader : sources.downloaders()) {
			final DownloadResult<Map<String, List<String>>> downloadResult;
			// Catalogues sharing their sources use the same downloaders, which are not thread-safe. Only one of them
			// loads the catalogue of a downloader at a time, the others then read the loaded catalogue.
			synchronized (downloader) {
				downloadResult = downloader.availableLibrariesAndVersions(monitor);
			}

			switch (downloadResult.status()) {
			case OK -> {
				final ManifestLookup lookup = new ManifestLookup(downloader, readArchives, status, monitor, claimed);
				// Without the dependencies, a version offered by several sources is listed once
				// per source, in lookup order. With them, only the first source that offers a
				// version describes it.
				toLibraryDescriptors(downloadResult.result(), fetchDependencies, lookup)
						.forEach((symbolicName, descriptors) -> refreshedLibs
								.computeIfAbsent(symbolicName, _ -> new ArrayList<>()).addAll(descriptors));
				if (lookup.missing().get() > 0) {
					// one warning per source instead of one per version
					status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound,
							downloader.getName(), Integer.valueOf(lookup.missing().get()))));
				}
				if (lookup.budget().deferred() > 0) {
					status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ArchivesNotRead,
							downloader.getName(), Integer.valueOf(lookup.budget().deferred()))));
				}
				status.add(Status.info(downloader.getName() + ": OK")); //$NON-NLS-1$
				sourceConfigured = true;
			}
			case NO_CONFIG -> {
				// a source without any configuration is skipped, as for library downloads
			}
			default -> {
				status.add(Status.error(downloader.getName() + ": " + downloadResult.message())); //$NON-NLS-1$
				sourceConfigured = true;
			}
			}
		}

		if (!sourceConfigured && status.isOK()) {
			status.add(Status.info(Messages.OnlineLibraryProvider_NoLibrarySource));
		}
		refreshedLibs.replaceAll((_, descriptors) -> List.copyOf(descriptors));
		availableLibs.set(Map.copyOf(refreshedLibs));

		return status;
	}

	/**
	 * @param project the project, or {@code null} for the workspace setting
	 * @return whether reading the manifest from the archive is enabled for the
	 *         project, if it has project settings, otherwise in the workspace
	 */
	private static boolean isReadingArchives(final IProject project) {
		if (project != null) {
			final IEclipsePreferences settings = new ProjectScope(project)
					.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
			if (settings.getBoolean(PreferenceProvider.PROJECT_STORE_ACTIVE, false)) {
				// The property page does not store a box that is not ticked. The preferences
				// service would return the workspace setting then.
				return settings.getBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false);
			}
		}
		return PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
				LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false, null);
	}

	private LibraryPackageDownloaderProvider.Result lookUpSources() {
		final LibraryPackageDownloaderProvider.Result shared = sharedSources != null ? sharedSources.getLastSources()
				: null;
		return shared != null ? shared : downloaderProvider.getActiveDownloaders();
	}

	/**
	 * Returns the library sources of the last refresh. Waits for a refresh that
	 * is still running.
	 *
	 * @return the sources, or {@code null} if this catalogue has not been
	 *         refreshed yet
	 */
	private synchronized LibraryPackageDownloaderProvider.Result getLastSources() {
		return lastSources;
	}

	/**
	 * What is needed to get the manifests of one source
	 *
	 * @param downloader   the source
	 * @param sourceKey    the identity of the source, see {@link SourceIdentities}
	 * @param readArchives read the manifest from the archive if the source offers
	 *                     no manifest
	 * @param status       collects the problems
	 * @param monitor      the progress monitor
	 * @param missing      number of versions whose manifest was not found
	 * @param budget       the archives that may still be downloaded from the source
	 *                     in this refresh
	 * @param claimed      the library versions offered by an earlier source of the
	 *                     refresh, as library name, line feed and version
	 */
	private record ManifestLookup(ILibraryPackageDownloader downloader, String sourceKey, boolean readArchives,
			MultiStatus status, IProgressMonitor monitor, AtomicInteger missing, ArchiveBudget budget,
			Set<String> claimed) {
		ManifestLookup(final ILibraryPackageDownloader downloader, final boolean readArchives, final MultiStatus status,
				final IProgressMonitor monitor, final Set<String> claimed) {
			this(downloader, SourceIdentities.of(downloader), readArchives, status, monitor, new AtomicInteger(),
					new ArchiveBudget(AbstractLibraryPackageDownloader.maxArchiveReadsPerRefresh(),
							AbstractLibraryPackageDownloader.maxArchiveBytes()),
					claimed);
		}
	}

	/**
	 * The archives that are downloaded from one source in one refresh to read their
	 * manifests: not more than a number of archives, and no more once the bytes
	 * received for them, also by failed downloads, add up to a limit. A source that
	 * offers many versions without a manifest, or archives that cannot be read,
	 * would otherwise cost a download of each of them in every refresh. The
	 * versions that are left are offered after later refreshes, as the manifests
	 * that were read are cached.
	 */
	private static final class ArchiveBudget {
		private final int maxArchives;
		private final long maxBytes;
		private int archives;
		private long bytes;
		private int deferred;

		ArchiveBudget(final int maxArchives, final long maxBytes) {
			this.maxArchives = maxArchives;
			this.maxBytes = maxBytes;
		}

		/**
		 * Take one archive from the budget.
		 *
		 * @return {@code true} if the archive may be downloaded, {@code false} if the
		 *         budget is used up, the version is counted as deferred
		 */
		boolean take() {
			if (archives >= maxArchives || bytes >= maxBytes) {
				deferred++;
				return false;
			}
			archives++;
			return true;
		}

		void add(final long size) {
			bytes += size;
		}

		/** @return the number of versions whose archive was not downloaded */
		int deferred() {
			return deferred;
		}
	}

	private static Map<String, List<LibraryDescriptor>> toLibraryDescriptors(final Map<String, List<String>> versions,
			final boolean fetchDependencies, final ManifestLookup lookup) {
		final Map<String, List<LibraryDescriptor>> descriptors = new HashMap<>();
		for (final Map.Entry<String, List<String>> library : versions.entrySet()) {
			final List<LibraryDescriptor> offered = new ArrayList<>();
			for (final String version : library.getValue()) {
				toLibraryDescriptor(library.getKey(), version, fetchDependencies, lookup).ifPresent(offered::add);
			}
			descriptors.put(library.getKey(), Collections.unmodifiableList(offered));
		}
		return descriptors;
	}

	/**
	 * Describes one version offered by the downloader. Nothing is returned for a
	 * version that cannot be parsed and, if the dependencies are fetched, for a
	 * version without a valid manifest: the manifest is not found (and, if enabled,
	 * cannot be read from the archive), cannot be downloaded or read, or has a
	 * dependency with a missing or invalid symbolic name or version range. Nothing
	 * is returned either for a library whose name is no valid symbolic name. A
	 * later refresh offers the version again once its manifest can be obtained.
	 *
	 * <p>
	 * If the dependencies are fetched, a version is described by the first source
	 * in the order of the lookup that offers it, as the installation also uses the
	 * first source that offers the library: a later source offering the same
	 * version is not asked for it, and the version is not offered from it if the
	 * manifest of the first source is unusable.
	 */
	private static Optional<LibraryDescriptor> toLibraryDescriptor(final String symbolicName, final String version,
			final boolean fetchDependencies, final ManifestLookup lookup) {
		final Version parsedVersion;
		try {
			parsedVersion = Version.valueOf(version);
		} catch (final IllegalArgumentException e) {
			return Optional.empty();
		}
		if (!fetchDependencies) {
			return Optional.of(new LibraryDescriptor(symbolicName, parsedVersion, Map.of()));
		}
		if (!LibraryPackageId.isValidSymbolicName(symbolicName)) {
			// a library is offered only with a valid symbolic name
			lookup.status().add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_InvalidLibraryName,
					lookup.downloader().getName(), symbolicName, parsedVersion)));
			return Optional.empty();
		}
		if (!lookup.claimed().add(symbolicName + '\n' + parsedVersion)) {
			// an earlier source describes the version, a later one must not replace it
			return Optional.empty();
		}
		final Map<String, VersionRange> dependencies;
		// Catalogues sharing a downloader download and read the same manifest files,
		// and the archives a manifest is read from. Only one of them does so at a time,
		// the others then find the manifest in the download folder. The archive of a
		// version is downloaded to the file the installation uses, see ArchiveLocks.
		try (ArchiveLocks.Held archive = lookup.readArchives() ? ArchiveLocks.lock(symbolicName, lookup.monitor())
				: null) {
			synchronized (lookup.downloader()) {
				// null if no valid manifest can be obtained, the problem is already reported
				dependencies = getDependencies(lookup, symbolicName, parsedVersion);
			}
		}
		return Optional.ofNullable(dependencies)
				.map(required -> new LibraryDescriptor(symbolicName, parsedVersion, required));
	}

	/**
	 * Read the dependencies of a version from its manifest: the manifest cached for
	 * the source, otherwise the manifest downloaded from the source, otherwise, if
	 * enabled, the manifest of its archive. A cached manifest that cannot be read,
	 * is the manifest of another library or version, or has a dependency with a
	 * missing or invalid symbolic name or version range is deleted, and one that
	 * cannot be read or is of another library or version is downloaded again. A
	 * downloaded one that is unusable is deleted if it lies in the download folder.
	 * A downloaded manifest in the download folder that is usable is moved into the
	 * cache of the source: a manifest cached for another source, or by an earlier
	 * version of the IDE, is not used.
	 *
	 * @return the dependencies, or {@code null} if the version is not offered: a
	 *         missing manifest is counted for the summary warning of the source,
	 *         any other problem is added to the status as a warning
	 */
	private static Map<String, VersionRange> getDependencies(final ManifestLookup lookup, final String symbolicName,
			final Version version) {
		final Path cache = manifestCachePath(lookup.sourceKey(), symbolicName, version);
		final Manifest manifest;
		synchronized (manifestLock(symbolicName, version)) {
			final Manifest cached = loadCachedManifest(cache, symbolicName, version);
			if (cached == null) {
				manifest = obtainManifest(lookup, symbolicName, version, cache);
				if (manifest == null) {
					return null;
				}
			} else if (rejectInvalidDependency(lookup, symbolicName, version, cached, cache)) {
				return null;
			} else {
				manifest = cached;
			}
		}

		final Map<String, VersionRange> dependencies = new HashMap<>();
		if (manifest.getDependencies() != null) {
			for (final Required req : manifest.getDependencies().getRequired()) {
				dependencies.put(req.getSymbolicName(), VersionComparator.parseVersionRange(req.getVersion()));
			}
		}

		return dependencies;
	}

	/**
	 * @return the manifest cached for the source, or {@code null} if there is none
	 *         or it cannot be read or is not the manifest of the library version,
	 *         in which case it is deleted
	 */
	private static Manifest loadCachedManifest(final Path cache, final String symbolicName, final Version version) {
		if (!Files.isRegularFile(cache)) {
			return null;
		}
		final Manifest manifest = loadManifest(cache);
		if (manifest != null && isManifestOf(manifest, symbolicName, version)) {
			return manifest;
		}
		// a damaged cache or the manifest of another library version does not block the
		// version: the manifest is downloaded again
		deleteDownload(cache);
		return null;
	}

	/**
	 * Gets the manifest from the source, or from the archive of the version if the
	 * source has none and it is enabled. A manifest that is usable and lies in the
	 * download folder is moved to {@code cache}.
	 *
	 * @return the manifest, or {@code null} if the version is not offered, see
	 *         {@link #getDependencies}
	 */
	private static Manifest obtainManifest(final ManifestLookup lookup, final String symbolicName,
			final Version version, final Path cache) {
		final ILibraryPackageDownloader downloader = lookup.downloader();
		final MultiStatus status = lookup.status();

		final DownloadResult<Path> result = downloader.downloadManifest(symbolicName, version, lookup.monitor());
		final Path manifestPath;
		if (result.status() == DownloadResult.Status.NOT_FOUND) {
			if (!lookup.readArchives()) {
				// the summary warning of the source names the preference
				lookup.missing().incrementAndGet();
				return null;
			}
			manifestPath = readManifestFromArchive(lookup, symbolicName, version, cache);
			if (manifestPath == null) {
				return null;
			}
		} else if (result.status() != DownloadResult.Status.OK) {
			status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestDownloadFailed,
					downloader.getName(), symbolicName, version, result.message())));
			return null;
		} else {
			manifestPath = result.result();
		}
		final Manifest manifest = loadManifest(manifestPath);
		if (manifest == null) {
			status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestUnreadable,
					downloader.getName(), symbolicName, version)));
			deleteDownload(manifestPath);
			return null;
		}
		if (!isManifestOf(manifest, symbolicName, version)) {
			status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestOfOtherLibrary,
					downloader.getName(), symbolicName, version)));
			deleteDownload(manifestPath);
			return null;
		}
		if (rejectInvalidDependency(lookup, symbolicName, version, manifest, manifestPath)) {
			return null;
		}
		if (!manifestPath.equals(cache) && isDownload(manifestPath)) {
			// the manifest file of the download folder is shared by the sources, the cache
			// is the one of this source
			try {
				moveToCache(manifestPath, cache);
			} catch (final IOException e) {
				// The manifest is used this time. The manifest file of the download folder is
				// shared by all sources and never read as a cache, so it is deleted: the next
				// refresh downloads the manifest again.
				deleteDownload(manifestPath);
			}
		}
		return manifest;
	}

	/**
	 * Reports a manifest with a dependency that cannot be resolved and deletes its
	 * file, if it lies in the download folder: it is not kept in the cache, a
	 * corrected manifest is downloaded on the next refresh.
	 *
	 * @return whether the manifest has such a dependency
	 */
	private static boolean rejectInvalidDependency(final ManifestLookup lookup, final String symbolicName,
			final Version version, final Manifest manifest, final Path manifestPath) {
		final Required invalid = findInvalidDependency(manifest);
		if (invalid == null) {
			return false;
		}
		lookup.status().add(Status
				.warning(invalidDependencyMessage(lookup.downloader().getName(), symbolicName, version, invalid)));
		deleteDownload(manifestPath);
		return true;
	}

	private static Object manifestLock(final String symbolicName, final Version version) {
		return MANIFEST_LOCKS[(symbolicName + '\n' + version).hashCode() & (MANIFEST_LOCKS.length - 1)];
	}

	/**
	 * @return the first dependency that cannot be resolved, as it has no usable
	 *         symbolic name or no valid version range, or {@code null} if there is
	 *         none
	 */
	private static Required findInvalidDependency(final Manifest manifest) {
		if (manifest.getDependencies() == null) {
			return null;
		}
		return manifest.getDependencies().getRequired().stream()
				.filter(req -> !hasSymbolicName(req) || !VersionComparator.isValidRange(req.getVersion())
						|| !isUsableName(req.getSymbolicName()))
				.findFirst().orElse(null);
	}

	private static String invalidDependencyMessage(final String source, final String symbolicName,
			final Version version, final Required invalid) {
		if (!hasSymbolicName(invalid)) {
			return MessageFormat.format(Messages.OnlineLibraryProvider_MissingDependencyName, source, symbolicName,
					version);
		}
		final String range = invalid.getVersion();
		if (range == null || range.isBlank()) {
			return MessageFormat.format(Messages.OnlineLibraryProvider_MissingDependencyRange, source, symbolicName,
					version, invalid.getSymbolicName());
		}
		if (!VersionComparator.isValidRange(range)) {
			return MessageFormat.format(Messages.OnlineLibraryProvider_InvalidDependencyRange, source, symbolicName,
					version, invalid.getSymbolicName(), range);
		}
		return MessageFormat.format(Messages.OnlineLibraryProvider_InvalidDependencyName, source, symbolicName, version,
				invalid.getSymbolicName());
	}

	private static boolean hasSymbolicName(final Required req) {
		return req.getSymbolicName() != null && !req.getSymbolicName().isBlank();
	}

	/**
	 * A dependency on an installed library is usable whatever the name of the
	 * library is.
	 *
	 * @return whether the name is a valid symbolic name or the name of an installed
	 *         library
	 */
	private static boolean isUsableName(final String dependencyName) {
		return LibraryPackageId.isValidSymbolicName(dependencyName)
				|| LibraryManager.INSTANCE.getExtractedLibraries().containsKey(dependencyName)
				|| LibraryManager.INSTANCE.getStandardLibraries().containsKey(dependencyName);
	}

	/** @return whether the manifest is the one of the given library version */
	private static boolean isManifestOf(final Manifest manifest, final String symbolicName, final Version version) {
		return symbolicName.equals(ManifestHelper.getSymbolicName(manifest, null))
				&& version.equals(ManifestHelper.getVersion(manifest, null));
	}

	/** @return the manifest, or {@code null} if it cannot be read */
	private static Manifest loadManifest(final Path manifestPath) {
		try {
			return ManifestHelper.getManifest(manifestPath);
		} catch (final RuntimeException e) {
			return null;
		}
	}

	/**
	 * The manifest of a library version that a source offered and that was checked
	 * is kept in a file of its own for the source: the name contains the identity
	 * of the source. The manifest files a source stores in the download folder as
	 * {@value LibraryManager#MANIFEST} are shared by all sources, so a manifest of
	 * another source cannot be told from one of this source and is not used. The
	 * file is the only trace of the manifest of the source in the cache, and is
	 * written completely or not at all.
	 */
	private static Path manifestCachePath(final String sourceKey, final String symbolicName, final Version version) {
		return downloadFolder().resolve(symbolicName + "-" + version) //$NON-NLS-1$
				.resolve(CACHED_MANIFEST_PREFIX + sourceKey.substring(0, CACHED_MANIFEST_KEY_LENGTH)
						+ CACHED_MANIFEST_SUFFIX);
	}

	private static Path downloadFolder() {
		return ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toPath()
				.resolve(LibraryManager.PACKAGE_DOWNLOAD_DIRECTORY);
	}

	/**
	 * @return the real path of the file, if it is a file in the download folder of
	 *         the workspace, otherwise {@code null}
	 */
	private static Path downloadedFile(final Path file) {
		try {
			final Path folder = downloadFolder().toRealPath();
			final Path realFile = file.toAbsolutePath().normalize().toRealPath();
			if (realFile.startsWith(folder) && !realFile.equals(folder) && Files.isRegularFile(realFile)) {
				return realFile;
			}
		} catch (final IOException e) {
			// not a file of the download folder
		}
		return null;
	}

	private static boolean isDownload(final Path file) {
		return downloadedFile(file) != null;
	}

	/**
	 * Delete a downloaded file, an invalid one or an archive that is not needed any
	 * more, if it lies in the download folder of the workspace. A file a source
	 * keeps elsewhere is not touched, nor are the installed libraries.
	 */
	private static void deleteDownload(final Path file) {
		if (file == null) {
			return;
		}
		final Path download = downloadedFile(file);
		if (download != null) {
			try {
				Files.delete(download);
			} catch (final IOException e) {
				// the file stays, the version is checked again on the next refresh
			}
		}
	}

	/**
	 * Download the archive of a version and keep its manifest in the cache of
	 * downloaded manifests of the source. The archive is deleted from the download
	 * folder once it was read, whatever the outcome (also if the operation is
	 * cancelled); the installation downloads it again. The caller holds the lock of
	 * the library name, see {@link ArchiveLocks}. A problem with the content of the
	 * archive, or an archive or a manifest above its size limit, is remembered for
	 * the session, see {@link #ARCHIVE_PROBLEMS}; after any other failed download
	 * or a file that is no ZIP archive, the next refresh downloads the archive
	 * again. Not more archives are downloaded from a source in one refresh than its
	 * {@link ArchiveBudget} allows, a remembered problem uses none.
	 *
	 * @param cache where the manifest is kept
	 * @return the cached manifest, or {@code null} if it could not be read or the
	 *         budget is used up (a problem is added to the status as a warning, the
	 *         version is not offered)
	 */
	private static Path readManifestFromArchive(final ManifestLookup lookup, final String symbolicName,
			final Version version, final Path cache) {
		final String source = lookup.downloader().getName();
		final String key = String.join("\n", lookup.sourceKey(), symbolicName, version.toString()); //$NON-NLS-1$
		final String knownProblem = ARCHIVE_PROBLEMS.get(key);
		if (knownProblem != null) {
			lookup.status().add(Status.warning(knownProblem));
			return null;
		}
		if (!lookup.budget().take()) {
			// summarized in one warning for the source
			return null;
		}
		final AtomicLong received = ReceivedBytes.start(lookup.downloader());
		final DownloadResult<Path> archive = lookup.downloader().downloadLibrary(symbolicName,
				new VersionRange(VersionRange.LEFT_CLOSED, version, version, VersionRange.RIGHT_CLOSED), version,
				lookup.monitor());
		if (archive.status() != DownloadResult.Status.OK || archive.result() == null) {
			// a downloader that reports success without a file is as good as a failure
			final String message = MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, source,
					symbolicName, version, archive.message());
			lookup.budget().add(received.get());
			if (received.get() > AbstractLibraryPackageDownloader.maxArchiveBytes()) {
				// the archive would use up the budget of every refresh, and the versions after
				// it would never be read
				ARCHIVE_PROBLEMS.put(key, message);
			}
			lookup.status().add(Status.warning(message));
			return null;
		}
		lookup.budget().add(sizeOf(archive.result()));
		try {
			return extractManifest(archive.result(), symbolicName, version, cache, lookup.monitor());
		} catch (final ArchiveContentException e) {
			final String message = e.format(source, symbolicName, version);
			ARCHIVE_PROBLEMS.put(key, message);
			lookup.status().add(Status.warning(message));
			return null;
		} catch (final ManifestTooLargeException e) {
			// the limit is a setting of the session: the archive is not read again
			final String message = MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, source,
					symbolicName, version, e.getMessage());
			ARCHIVE_PROBLEMS.put(key, message);
			lookup.status().add(Status.warning(message));
			return null;
		} catch (final NotAZipArchiveException e) {
			lookup.status()
					.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed,
							source, symbolicName, version, e.getMessage())));
			return null;
		} catch (final IOException e) {
			lookup.status()
					.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed,
							source, symbolicName, version, e.getMessage())));
			return null;
		} finally {
			// the archive was downloaded only to read its manifest, the installation
			// downloads it again
			deleteDownload(archive.result());
		}
	}

	private static long sizeOf(final Path file) {
		try {
			return Files.size(file);
		} catch (final IOException e) {
			// not counted
			return 0;
		}
	}

	/**
	 * Copy the manifest of the library folder of an archive to {@code target}, the
	 * cache of downloaded manifests of the source.
	 *
	 * <p>
	 * The archive is read once from the start, entry by entry; an archive that
	 * cannot be read this way is damaged. Every entry is read to its end, so that
	 * the sizes and checksums are checked, within the limits
	 * {@value #MAX_ARCHIVE_ENTRIES} entries and {@value #MAX_INFLATED_BYTES}
	 * uncompressed bytes; the progress monitor is checked for every buffer read.
	 *
	 * <p>
	 * The library folder is the first segment of the path of the first content
	 * entry, as the installation takes it. An entry that is not content is the root
	 * itself (for example {@code ./}), a file in the root of the archive, an entry
	 * of the metadata folder of macOS, and an entry without a name; a directory
	 * entry of one segment is content. The manifest must lie directly in this
	 * folder. An entry named {@value LibraryManager#MANIFEST}, whatever its case,
	 * at any other place of the archive, except the metadata folder of macOS, is a
	 * manifest as well, and an archive with several manifests is rejected, as it is
	 * not known which one the installation uses; so is an archive whose only
	 * manifest is not in the library folder. Only an entry named exactly as the
	 * manifest is used, as the import does not find another case on a
	 * case-sensitive file system; an archive without such an entry is an archive
	 * without manifest. The manifest is not required to be in a folder named after
	 * the library version, but it has to be the manifest of the library version.
	 *
	 * <p>
	 * An entry whose name the installation rejects, one with a parent segment
	 * ({@code ..}) or an absolute name, makes the archive invalid wherever it lies
	 * in the archive, so that its version is not offered.
	 *
	 * <p>
	 * Known residual: the installation rejects an archive that has content in a
	 * second top-level folder, but this reading does not check that, so a version
	 * of such an archive can be offered and then fails when the change is applied,
	 * with a visible error.
	 *
	 * @param target where the manifest is cached
	 * @return the cached manifest
	 * @throws ArchiveContentException   if the archive is damaged, has an entry
	 *                                   with an unsafe name, has no manifest,
	 *                                   several manifests or its only manifest
	 *                                   outside of the library folder, is above the
	 *                                   limits, or has a manifest that is empty,
	 *                                   cannot be read, is the manifest of another
	 *                                   library or version, or has an unusable
	 *                                   dependency
	 * @throws NotAZipArchiveException   if the downloaded file is no ZIP archive at
	 *                                   all
	 * @throws ManifestTooLargeException if the manifest exceeds the metadata limit
	 * @throws IOException               if the archive file cannot be read or the
	 *                                   manifest cannot be written
	 */
	private static Path extractManifest(final Path archive, final String symbolicName, final Version version,
			final Path target, final IProgressMonitor monitor) throws IOException {
		checkCanceled(monitor);
		Path partial = null;
		long manifestBytes = 0;
		try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(Files.newInputStream(archive)))) {
			final ArchiveReader reader = new ArchiveReader(zip, monitor);
			String libraryFolder = null;
			int manifests = 0;
			int exactNames = 0;
			ZipEntry entry;
			while ((entry = reader.nextEntry()) != null) {
				if (ArchiveEntryNames.isUnsafe(entry.getName())) {
					// the installation rejects the whole archive for such an entry
					throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName);
				}
				final List<String> segments = pathSegments(entry.getName());
				if (libraryFolder == null && isContent(entry, segments)) {
					libraryFolder = segments.getFirst();
				}
				if (!isManifest(entry, segments)) {
					reader.skipEntry();
					continue;
				}
				if (++manifests > 1) {
					throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest);
				}
				// only the exact name is found by the import, a name in another case is none
				final boolean exactName = LibraryManager.MANIFEST.equals(segments.getLast());
				exactNames += exactName ? 1 : 0;
				if (exactName && segments.size() == 2 && segments.getFirst().equals(libraryFolder)) {
					Files.createDirectories(target.getParent());
					partial = Files.createTempFile(target.getParent(), "manifest-", //$NON-NLS-1$
							".part"); //$NON-NLS-1$
					manifestBytes = reader.copyEntry(entry, partial);
				} else {
					reader.skipEntry();
				}
			}
			if (reader.entries() == 0) {
				throw withoutEntries(archive);
			}
			checkEndRecord(archive, reader.entries());
			if (exactNames == 0) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveWithoutManifest);
			}
			if (partial == null) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveManifestOutsideLibraryFolder);
			}
			final Manifest copied = manifestBytes == 0 ? null : loadManifest(partial);
			if (copied == null) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveInvalidManifest);
			}
			if (!isManifestOf(copied, symbolicName, version)) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary);
			}
			if (findInvalidDependency(copied) != null) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveInvalidDependency);
			}
			moveToCache(partial, target);
			return target;
		} finally {
			deleteQuietly(partial);
		}
	}

	/**
	 * Delete the staging file of a manifest copy. A file that cannot be deleted
	 * stays, and the problem that ended the copy is not replaced by it.
	 */
	private static void deleteQuietly(final Path partial) {
		if (partial != null) {
			try {
				Files.deleteIfExists(partial);
			} catch (final IOException e) {
				// the file stays, nothing reads it
			}
		}
	}

	private static void checkCanceled(final IProgressMonitor monitor) {
		if (monitor != null && monitor.isCanceled()) {
			throw new OperationCanceledException();
		}
	}

	/**
	 * The path of an entry without empty segments and segments that name the same
	 * folder, in which the entry is stored by both kinds of path separators.
	 */
	private static List<String> pathSegments(final String entryName) {
		final List<String> segments = new ArrayList<>(List.of(entryName.replace('\\', '/').split("/"))); //$NON-NLS-1$
		segments.removeIf(segment -> segment.isEmpty() || ".".equals(segment)); //$NON-NLS-1$
		return segments;
	}

	/**
	 * Whether the installation takes the entry as content of a library, and not as
	 * the root, a file in the root of the archive or part of the metadata folder of
	 * macOS. The first segment of the first content entry is the library folder.
	 */
	private static boolean isContent(final ZipEntry entry, final List<String> segments) {
		return !segments.isEmpty() && !MACOS_METADATA_FOLDER.equals(segments.getFirst())
				&& (segments.size() > 1 || entry.isDirectory() || entry.getName().endsWith("\\")); //$NON-NLS-1$
	}

	private static boolean isManifest(final ZipEntry entry, final List<String> segments) {
		// the name is compared ignoring the case: the installation overwrites the
		// manifest of a case-insensitive file system with the later one of an archive
		// with manifest and MANIFEST.MF
		return !entry.isDirectory() && !segments.isEmpty()
				&& LibraryManager.MANIFEST.equalsIgnoreCase(segments.getLast())
				&& !MACOS_METADATA_FOLDER.equals(segments.getFirst());
	}

	/**
	 * The archive has no entry that can be streamed: an empty archive without
	 * manifest, a damaged archive, or no archive at all.
	 */
	private static IOException withoutEntries(final Path archive) throws IOException {
		return switch (signatureOf(archive)) {
		// e.g. the HTML page of a proxy: the next download may give the archive
		case NONE -> new NotAZipArchiveException();
		case EMPTY_ARCHIVE -> new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveWithoutManifest);
		// not an archive that is read from its start, e.g. a self-extracting archive or
		// damaged data
		case RECORDS -> new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged);
		};
	}

	/**
	 * Replace the target atomically, or, if the file system cannot do that,
	 * without.
	 */
	private static void moveToCache(final Path partial, final Path target) throws IOException {
		try {
			Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (final AtomicMoveNotSupportedException e) {
			Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/** Which ZIP records a file that cannot be read entry by entry contains */
	private enum ZipSignature {
		/** no ZIP record: the file is no ZIP archive */
		NONE,
		/**
		 * starts with the end of central directory record: the archive has no entries
		 */
		EMPTY_ARCHIVE,
		/**
		 * starts with another ZIP record, or ends with the end of central directory
		 * record
		 */
		RECORDS
	}

	/**
	 * Which ZIP records a file contains: it starts with the signature of a ZIP
	 * record (a local file header, the end of central directory record of an empty
	 * archive, or a spanning marker), or its last {@value #END_RECORD_SEARCH_BYTES}
	 * bytes contain the signature of the end of central directory record, as an
	 * archive with data before it, such as a self-extracting archive, does. Reads
	 * at most these bytes.
	 *
	 * @throws IOException if the file cannot be read
	 */
	private static ZipSignature signatureOf(final Path archive) throws IOException {
		try (SeekableByteChannel channel = Files.newByteChannel(archive)) {
			final long size = channel.size();
			final ByteBuffer start = ByteBuffer.allocate((int) Math.min(size, Integer.BYTES))
					.order(ByteOrder.LITTLE_ENDIAN);
			while (start.hasRemaining() && channel.read(start) >= 0) {
				// read the start of the file
			}
			if (start.position() == Integer.BYTES) {
				final int signature = start.getInt(0);
				if (signature == END_RECORD_SIGNATURE) {
					return ZipSignature.EMPTY_ARCHIVE;
				}
				if (ZIP_START_SIGNATURES.contains(Integer.valueOf(signature))) {
					return ZipSignature.RECORDS;
				}
			}
			final ByteBuffer end = readEnd(channel, size);
			return indexOfEndRecord(end.array(), end.position(), false) >= 0 ? ZipSignature.RECORDS : ZipSignature.NONE;
		}
	}

	/**
	 * Read the last {@value #END_RECORD_SEARCH_BYTES} bytes of a file, or the whole
	 * file if it is shorter.
	 */
	private static ByteBuffer readEnd(final SeekableByteChannel channel, final long size) throws IOException {
		final ByteBuffer end = ByteBuffer.allocate((int) Math.min(size, END_RECORD_SEARCH_BYTES));
		channel.position(size - end.capacity());
		while (end.hasRemaining() && channel.read(end) >= 0) {
			// read the end of the file
		}
		return end;
	}

	/**
	 * Find the last signature of the end of central directory record.
	 *
	 * @param length          the number of bytes of {@code bytes} that were read
	 * @param commentEndsFile whether the record has to be the end of the file: the
	 *                        length of its comment gives the end of the bytes. This
	 *                        is stricter than the installation, which accepts data
	 *                        after the record. A signature in the comment of the
	 *                        archive is no record then.
	 * @return the index of the signature, or -1 if there is none
	 */
	private static int indexOfEndRecord(final byte[] bytes, final int length, final boolean commentEndsFile) {
		for (int i = length - Integer.BYTES; i >= 0; i--) {
			if (bytes[i] == 'P' && bytes[i + 1] == 'K' && bytes[i + 2] == 5 && bytes[i + 3] == 6 && (!commentEndsFile
					|| (i + END_RECORD_BYTES <= length && i + END_RECORD_BYTES + commentLength(bytes, i) == length))) {
				return i;
			}
		}
		return -1;
	}

	private static int commentLength(final byte[] bytes, final int endRecord) {
		return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getShort(endRecord + 20) & 0xFFFF;
	}

	/**
	 * The archive was read entry by entry from its start. Check that it ends with
	 * its central directory: its end of central directory record and its comment
	 * have to end exactly at the end of the file, and its number of entries has to
	 * be the one of the entries that were read. This is deliberately stricter than
	 * the installation, which opens the archive with {@code ZipFile} and accepts
	 * data after the end record, and corrects some wrong numbers of entries: such
	 * an archive is not offered by the catalogue, although it could be installed.
	 * This does not read the central directory itself, and not the number of an
	 * archive with more than 65534 entries (ZIP64). Reads at most
	 * {@value #END_RECORD_SEARCH_BYTES} bytes.
	 *
	 * @param entries the number of entries that were read
	 * @throws ArchiveContentException if the archive is damaged
	 * @throws IOException             if the file cannot be read
	 */
	private static void checkEndRecord(final Path archive, final int entries) throws IOException {
		try (SeekableByteChannel channel = Files.newByteChannel(archive)) {
			final ByteBuffer end = readEnd(channel, channel.size());
			final int index = indexOfEndRecord(end.array(), end.position(), true);
			if (index < 0) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged);
			}
			final int counted = ByteBuffer.wrap(end.array()).order(ByteOrder.LITTLE_ENDIAN).getShort(index + 10)
					& 0xFFFF;
			if (counted != ZIP64_ENTRY_COUNT && counted != entries) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged);
			}
		}
	}

	private static IOException manifestTooLarge(final long limit) {
		return new ManifestTooLargeException(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				LibraryManager.MANIFEST, Long.valueOf(limit),
				AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY));
	}

	/**
	 * Reads an archive entry by entry. ZIP format errors are archive content
	 * problems: a ZipException for an invalid structure, compression method,
	 * compressed data, size or checksum, an EOFException for data that ends too
	 * early. Other failures of the local file system are passed on unchanged.
	 */
	private static final class ArchiveReader {
		private final ZipInputStream zip;
		private final IProgressMonitor monitor;
		private final byte[] buffer = new byte[COPY_BUFFER_BYTES];
		private int entries;
		private long inflated;

		ArchiveReader(final ZipInputStream zip, final IProgressMonitor monitor) {
			this.zip = zip;
			this.monitor = monitor;
		}

		/** @return the number of entries read so far */
		int entries() {
			return entries;
		}

		/** @return the next entry, or {@code null} if there is none */
		ZipEntry nextEntry() throws IOException {
			checkCanceled(monitor);
			final ZipEntry entry;
			try {
				entry = zip.getNextEntry();
			} catch (final ZipException | EOFException e) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged, e);
			}
			if (entry != null && ++entries > MAX_ARCHIVE_ENTRIES) {
				throw ArchiveContentException.aboveLimits();
			}
			return entry;
		}

		/** Reads the rest of the entry, which verifies its size and checksum. */
		void skipEntry() throws IOException {
			while (read() != -1) {
				// the content is of no use
			}
		}

		/**
		 * Copies the rest of the entry, limited to the metadata size of a manifest
		 * download, to a file.
		 *
		 * @return the number of bytes copied
		 */
		long copyEntry(final ZipEntry entry, final Path file) throws IOException {
			final long limit = AbstractLibraryPackageDownloader.maxMetadataBytes();
			if (entry.getSize() > limit) {
				throw manifestTooLarge(limit);
			}
			long total = 0;
			try (OutputStream out = Files.newOutputStream(file)) {
				int read;
				while ((read = read()) != -1) {
					total += read;
					if (total > limit) {
						throw manifestTooLarge(limit);
					}
					out.write(buffer, 0, read);
				}
			}
			return total;
		}

		private int read() throws IOException {
			checkCanceled(monitor);
			final int read;
			try {
				read = zip.read(buffer);
			} catch (final ZipException | EOFException e) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged, e);
			}
			if (read > 0) {
				inflated += read;
				if (inflated > MAX_INFLATED_BYTES) {
					throw ArchiveContentException.aboveLimits();
				}
			}
			return read;
		}
	}

	/**
	 * The problems of archives that are remembered, the least recently used one is
	 * forgotten first.
	 */
	private static final class RecentProblems extends LinkedHashMap<String, String> {
		private static final long serialVersionUID = 1L;

		RecentProblems() {
			super(16, 0.75f, true);
		}

		@Override
		protected boolean removeEldestEntry(final Map.Entry<String, String> eldest) {
			return size() > MAX_ARCHIVE_PROBLEMS;
		}
	}

	/**
	 * The archive has no manifest that can be used, or it is a damaged ZIP archive.
	 * The downloaded archive is invalid and deleted.
	 */
	private static final class ArchiveContentException extends IOException {
		private static final long serialVersionUID = 1L;

		/** the message with the placeholders source, library and version */
		private final String pattern;

		/** the values of the placeholders after those */
		private final transient Object[] details;

		ArchiveContentException(final String pattern) {
			super(pattern);
			this.pattern = pattern;
			this.details = new Object[0];
		}

		ArchiveContentException(final String pattern, final IOException cause) {
			super(pattern, cause);
			this.pattern = pattern;
			this.details = new Object[0];
		}

		private ArchiveContentException(final String pattern, final Object[] details) {
			super(pattern);
			this.pattern = pattern;
			this.details = details;
		}

		/**
		 * The archive has more entries or content than is read to find its manifest.
		 */
		static ArchiveContentException aboveLimits() {
			return new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveTooLarge, new Object[] {
					// as text: a number would be grouped by the locale ("50,000")
					String.valueOf(MAX_ARCHIVE_ENTRIES), String.valueOf(MAX_INFLATED_BYTES / BYTES_PER_MIB) });
		}

		String format(final String source, final String symbolicName, final Version version) {
			final List<Object> arguments = new ArrayList<>(List.of(source, symbolicName, version));
			arguments.addAll(Arrays.asList(details));
			return MessageFormat.format(pattern, arguments.toArray());
		}
	}

	/**
	 * The downloaded file is no ZIP archive at all, for example the HTML page of a
	 * proxy. The downloaded file is invalid and deleted.
	 */
	private static final class NotAZipArchiveException extends IOException {
		private static final long serialVersionUID = 1L;

		NotAZipArchiveException() {
			super(Messages.OnlineLibraryProvider_NotAZipArchive);
		}
	}

	/**
	 * The manifest of the archive exceeds the metadata limit. The archive is not
	 * kept. The problem is remembered for the session, so the archive is not
	 * downloaded again: the limit is a setting of the session.
	 */
	private static final class ManifestTooLargeException extends IOException {
		private static final long serialVersionUID = 1L;

		ManifestTooLargeException(final String message) {
			super(message);
		}
	}

	@Override
	protected Map<String, List<LibraryDescriptor>> getLibraryLookup() {
		return availableLibs.get();
	}
}
