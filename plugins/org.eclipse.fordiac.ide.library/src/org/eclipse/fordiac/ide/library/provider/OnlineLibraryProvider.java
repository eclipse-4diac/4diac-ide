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
 *   Andrii Kozhushko - do not offer versions without a valid manifest
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.provider;

import java.io.IOException;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryPackageId;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.internal.SourceIdentities;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.library.Required;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

public class OnlineLibraryProvider extends AbstractLibraryProvider {

	private static final String CACHED_MANIFEST_PREFIX = "MANIFEST-"; //$NON-NLS-1$
	private static final String CACHED_MANIFEST_SUFFIX = ".MF"; //$NON-NLS-1$
	/**
	 * the part of the identity of the source in the name of its cached manifest, in
	 * hexadecimal digits
	 */
	private static final int CACHED_MANIFEST_KEY_LENGTH = 32;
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
	private final OnlineLibraryProvider sharedSources;
	// the library sources of the last refresh, guarded by this
	private LibraryPackageDownloaderProvider.Result lastSources;

	public OnlineLibraryProvider() {
		this(new LibraryPackageDownloaderProvider());
	}

	public OnlineLibraryProvider(final LibraryPackageDownloaderProvider downloaderProvider) {
		this.downloaderProvider = Objects.requireNonNull(downloaderProvider);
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
		this.downloaderProvider = Objects.requireNonNull(sharedSources).downloaderProvider;
		this.sharedSources = sharedSources;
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

		for (final ILibraryPackageDownloader downloader : sources.downloaders()) {
			final DownloadResult<Map<String, List<String>>> downloadResult;
			// Catalogues sharing their sources use the same downloaders, which are not thread-safe. Only one of them
			// loads the catalogue of a downloader at a time, the others then read the loaded catalogue.
			synchronized (downloader) {
				downloadResult = downloader.availableLibrariesAndVersions(monitor);
			}

			switch (downloadResult.status()) {
			case OK -> {
				final ManifestLookup lookup = new ManifestLookup(downloader, status, monitor, claimed);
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
	 * @param downloader the source
	 * @param sourceKey  the identity of the source, see {@link SourceIdentities}
	 * @param status     collects the problems
	 * @param monitor    the progress monitor
	 * @param missing    number of versions whose manifest was not found
	 * @param claimed    the library versions offered by an earlier source of the
	 *                   refresh, as library name, line feed and version
	 */
	private record ManifestLookup(ILibraryPackageDownloader downloader, String sourceKey, MultiStatus status,
			IProgressMonitor monitor, AtomicInteger missing, Set<String> claimed) {
		ManifestLookup(final ILibraryPackageDownloader downloader, final MultiStatus status,
				final IProgressMonitor monitor, final Set<String> claimed) {
			this(downloader, SourceIdentities.of(downloader), status, monitor, new AtomicInteger(), claimed);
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
	 * version without a valid manifest: the manifest is not found, cannot be
	 * downloaded or read, or has a dependency with a missing or invalid symbolic
	 * name or version range. Nothing is returned either for a library whose name is
	 * no valid symbolic name. A later refresh offers the version again once its
	 * manifest can be obtained.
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
		// Catalogues sharing a downloader download and read the same manifest files.
		// Only one of them does so at a time, the others then find the manifest in the
		// download folder.
		synchronized (lookup.downloader()) {
			// null if no valid manifest can be obtained, the problem is already reported
			dependencies = getDependencies(lookup, symbolicName, parsedVersion);
		}
		return Optional.ofNullable(dependencies)
				.map(required -> new LibraryDescriptor(symbolicName, parsedVersion, required));
	}

	/**
	 * Read the dependencies of a version from its manifest: the manifest cached for
	 * the source, otherwise the manifest downloaded from the source. A cached
	 * manifest that cannot be read, is the manifest of another library or version,
	 * or has a dependency with a missing or invalid symbolic name or version range
	 * is deleted, and one that cannot be read or is of another library or version
	 * is downloaded again. A downloaded one that is unusable is deleted if it lies
	 * in the download folder. A downloaded manifest in the download folder that is
	 * usable is moved into the cache of the source: a manifest cached for another
	 * source, or by an earlier version of the IDE, is not used.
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
	 * Gets the manifest from the source. A manifest that is usable and lies in the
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
			// counted for the summary warning of the source
			lookup.missing().incrementAndGet();
			return null;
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
	 * Delete a downloaded file that is not needed any more, as it is invalid or has
	 * been moved, if it lies in the download folder of the workspace. A file a
	 * source keeps elsewhere is not touched, nor are the installed libraries.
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

	@Override
	protected Map<String, List<LibraryDescriptor>> getLibraryLookup() {
		return availableLibs.get();
	}
}
