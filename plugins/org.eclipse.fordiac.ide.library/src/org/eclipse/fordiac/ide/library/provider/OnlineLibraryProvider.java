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

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Status;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.AbstractLibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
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

	/**
	 * The signatures a ZIP archive can start with, read as little-endian int: a
	 * local file header (PK\3\4), the end of central directory record of an empty
	 * archive (PK\5\6), and the markers of a spanned or split archive (PK\7\8,
	 * PK00)
	 */
	private static final Set<Integer> ZIP_START_SIGNATURES = Set.of(Integer.valueOf(0x04034b50),
			Integer.valueOf(0x06054b50), Integer.valueOf(0x08074b50), Integer.valueOf(0x30304b50));

	/**
	 * The end of central directory record with the longest comment: 22 bytes and
	 * up to 65535 bytes of comment
	 */
	private static final int END_RECORD_SEARCH_BYTES = 22 + 0xFFFF;

	/**
	 * The problem with the content of an archive (no manifest, several manifests,
	 * a manifest that is empty or cannot be read, damaged ZIP archive) by source,
	 * library and version: such an archive is not downloaded again in this
	 * session. The version is not offered, but each refresh asks the source for
	 * its manifest first, so the version is offered again as soon as the source
	 * offers one. A failed download and a downloaded file that is no ZIP archive
	 * at all are not remembered.
	 */
	private static final Map<String, String> ARCHIVE_PROBLEMS = new ConcurrentHashMap<>();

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
	 * Creates a catalogue that reuses the library sources of another catalogue,
	 * see {@link #OnlineLibraryProvider(OnlineLibraryProvider)}.
	 *
	 * @param sharedSources the catalogue whose library sources are reused
	 * @param project       project whose library preferences apply, or
	 *                      {@code null} for the workspace preferences
	 */
	public OnlineLibraryProvider(final OnlineLibraryProvider sharedSources, final IProject project) {
		this.downloaderProvider = Objects.requireNonNull(sharedSources).downloaderProvider;
		this.sharedSources = sharedSources;
		this.project = project;
	}

	@Override
	public synchronized IStatus refresh(final IProgressMonitor monitor, final boolean fetchDependencies) {
		final Map<String, List<LibraryDescriptor>> refreshedLibs = new HashMap<>();
		final MultiStatus status = new MultiStatus(PLUGIN_ID, IStatus.OK, "Download versions status"); //$NON-NLS-1$
		boolean sourceConfigured = false;
		final var sources = lookUpSources();
		lastSources = sources;
		status.merge(sources.status());
		final boolean readArchives = PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
				LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false, project);

		for (final ILibraryPackageDownloader downloader : sources.downloaders()) {
			final DownloadResult<Map<String, List<String>>> downloadResult;
			// Catalogues sharing their sources use the same downloaders, which are not thread-safe. Only one of them
			// loads the catalogue of a downloader at a time, the others then read the loaded catalogue.
			synchronized (downloader) {
				downloadResult = downloader.availableLibrariesAndVersions(monitor);
			}

			switch (downloadResult.status()) {
			case OK -> {
				final ManifestLookup lookup = new ManifestLookup(downloader, readArchives, status, monitor);
				// a version offered by several sources is listed once per source, in lookup order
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
	 * @param downloader   the source
	 * @param readArchives read the manifest from the archive if the source offers
	 *                     no manifest
	 * @param status       collects the problems
	 * @param monitor      the progress monitor
	 * @param missing      number of versions whose manifest was not found
	 */
	private record ManifestLookup(ILibraryPackageDownloader downloader, boolean readArchives, MultiStatus status,
			IProgressMonitor monitor, AtomicInteger missing) {
		ManifestLookup(final ILibraryPackageDownloader downloader, final boolean readArchives,
				final MultiStatus status, final IProgressMonitor monitor) {
			this(downloader, readArchives, status, monitor, new AtomicInteger());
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
	 * version without a valid manifest: the manifest is not found (and, if
	 * enabled, cannot be read from the archive), cannot be downloaded or read, or
	 * has an invalid dependency range. A later refresh offers the version again
	 * once its manifest can be obtained.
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
		final Map<String, VersionRange> dependencies;
		// Catalogues sharing a downloader download and read the same manifest files, and the archives a manifest is
		// read from. Only one of them does so at a time, the others then find the manifest in the download folder.
		synchronized (lookup.downloader()) {
			// null if no valid manifest can be obtained, the problem is already reported
			dependencies = getDependencies(lookup, symbolicName, parsedVersion);
		}
		return Optional.ofNullable(dependencies)
				.map(required -> new LibraryDescriptor(symbolicName, parsedVersion, required));
	}

	/**
	 * Read the dependencies of a version from its manifest: the cached manifest,
	 * otherwise the manifest downloaded from the source, otherwise, if enabled,
	 * the manifest of its archive. A cached or downloaded manifest that cannot be
	 * read or has an invalid dependency range is deleted if it lies in the
	 * download folder; a cached one that cannot be read is downloaded again.
	 *
	 * @return the dependencies, or {@code null} if the version is not offered: a
	 *         missing manifest is counted for the summary warning of the source,
	 *         any other problem is added to the status as a warning
	 */
	private static Map<String, VersionRange> getDependencies(final ManifestLookup lookup, final String symbolicName,
			final Version version) {
		final ILibraryPackageDownloader downloader = lookup.downloader();
		final MultiStatus status = lookup.status();

		Path manifestPath = getCachedManifestPath(symbolicName, version);
		Manifest manifest = manifestPath != null ? loadManifest(manifestPath) : null;
		if (manifestPath != null && manifest == null) {
			// a damaged cache does not block the version: the manifest is downloaded again
			deleteInvalidDownload(manifestPath);
		}
		if (manifest == null) {
			final DownloadResult<Path> result = downloader.downloadManifest(symbolicName, version, lookup.monitor());
			if (result.status() == DownloadResult.Status.NOT_FOUND) {
				if (!lookup.readArchives()) {
					// the summary warning of the source names the preference
					lookup.missing().incrementAndGet();
					return null;
				}
				manifestPath = readManifestFromArchive(lookup, symbolicName, version);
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
			manifest = loadManifest(manifestPath);
			if (manifest == null) {
				status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestUnreadable,
						downloader.getName(), symbolicName, version)));
				deleteInvalidDownload(manifestPath);
				return null;
			}
		}

		final Map<String, VersionRange> dependencies = new HashMap<>();
		if (manifest.getDependencies() != null) {
			for (final Required req : manifest.getDependencies().getRequired()) {
				try {
					dependencies.put(req.getSymbolicName(), VersionComparator.parseVersionRange(req.getVersion()));
				} catch (final IllegalArgumentException e) {
					status.add(Status.warning(MessageFormat.format(Messages.OnlineLibraryProvider_InvalidDependencyRange,
							downloader.getName(), symbolicName, version, req.getSymbolicName(), req.getVersion())));
					// not kept in the cache: a corrected manifest is downloaded on the next refresh
					deleteInvalidDownload(manifestPath);
					return null;
				}
			}
		}

		return dependencies;
	}

	/** @return the manifest, or {@code null} if it cannot be read */
	private static Manifest loadManifest(final Path manifestPath) {
		try {
			return ManifestHelper.getManifest(manifestPath);
		} catch (final RuntimeException e) {
			return null;
		}
	}

	private static Path getCachedManifestPath(final String symbolicName, final Version version) {
		final Path cachedManifest = manifestCachePath(symbolicName, version);
		return Files.isRegularFile(cachedManifest) ? cachedManifest : null;
	}

	private static Path manifestCachePath(final String symbolicName, final Version version) {
		return downloadFolder().resolve(symbolicName + "-" + version) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
	}

	private static Path downloadFolder() {
		return ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toPath()
				.resolve(LibraryManager.PACKAGE_DOWNLOAD_DIRECTORY);
	}

	/**
	 * Delete an invalid downloaded file, if it lies in the download folder of the
	 * workspace. A file a source keeps elsewhere is not touched, nor are the
	 * installed libraries.
	 */
	private static void deleteInvalidDownload(final Path file) {
		try {
			final Path folder = downloadFolder().toRealPath();
			final Path realFile = file.toAbsolutePath().normalize().toRealPath();
			if (realFile.startsWith(folder) && !realFile.equals(folder) && Files.isRegularFile(realFile)) {
				Files.delete(realFile);
			}
		} catch (final IOException e) {
			// the file stays, the version is checked again on the next refresh
		}
	}

	/**
	 * Download the archive of a version and keep its manifest in the cache of
	 * downloaded manifests. An archive that is no ZIP archive, is damaged or has
	 * no usable manifest, or whose manifest exceeds the metadata limit, is deleted
	 * if it lies in the download folder. A problem
	 * with the content of the archive is remembered for the session, see
	 * {@link #ARCHIVE_PROBLEMS}; after a failed download or a file that is no ZIP
	 * archive, the next refresh downloads the archive again.
	 *
	 * @return the cached manifest, or {@code null} if it could not be read (the
	 *         problem is added to the status as a warning, the version is not
	 *         offered)
	 */
	private static Path readManifestFromArchive(final ManifestLookup lookup, final String symbolicName,
			final Version version) {
		final String source = lookup.downloader().getName();
		final String key = String.join("\n", source, symbolicName, version.toString()); //$NON-NLS-1$
		final String knownProblem = ARCHIVE_PROBLEMS.get(key);
		if (knownProblem != null) {
			lookup.status().add(Status.warning(knownProblem));
			return null;
		}
		final DownloadResult<Path> archive = lookup.downloader().downloadLibrary(symbolicName,
				new VersionRange(VersionRange.LEFT_CLOSED, version, version, VersionRange.RIGHT_CLOSED), version,
				lookup.monitor());
		if (archive.status() != DownloadResult.Status.OK) {
			lookup.status().add(Status.warning(MessageFormat.format(
					Messages.OnlineLibraryProvider_ArchiveDownloadFailed, source, symbolicName, version,
					archive.message())));
			return null;
		}
		try {
			return extractManifest(archive.result(), symbolicName + "-" + version, //$NON-NLS-1$
					manifestCachePath(symbolicName, version), lookup.monitor());
		} catch (final ArchiveContentException e) {
			final String message = e.format(source, symbolicName, version);
			ARCHIVE_PROBLEMS.put(key, message);
			lookup.status().add(Status.warning(message));
			deleteInvalidDownload(archive.result());
			return null;
		} catch (final NotAZipArchiveException | ManifestTooLargeException e) {
			lookup.status().add(Status.warning(MessageFormat.format(
					Messages.OnlineLibraryProvider_ArchiveDownloadFailed, source, symbolicName, version,
					e.getMessage())));
			deleteInvalidDownload(archive.result());
			return null;
		} catch (final IOException e) {
			lookup.status().add(Status.warning(MessageFormat.format(
					Messages.OnlineLibraryProvider_ArchiveDownloadFailed, source, symbolicName, version,
					e.getMessage())));
			return null;
		}
	}

	/**
	 * Copy the manifest of the library folder of an archive to {@code target}. The
	 * manifest lies directly in a top-level folder of the archive: the folder named
	 * after the library version, otherwise the only folder that has one.
	 *
	 * @return {@code target}
	 * @throws ArchiveContentException   if the archive is a damaged ZIP
	 *                                   archive, has no such manifest, the
	 *                                   manifests of several other folders, or
	 *                                   a manifest that is empty or cannot be
	 *                                   read
	 * @throws NotAZipArchiveException   if the downloaded file is no ZIP
	 *                                   archive at all
	 * @throws ManifestTooLargeException if the manifest exceeds the metadata
	 *                                   limit
	 * @throws IOException               if the archive file cannot be read or
	 *                                   the manifest cannot be written
	 */
	private static Path extractManifest(final Path archive, final String folderName, final Path target,
			final IProgressMonitor monitor) throws IOException {
		if (monitor != null && monitor.isCanceled()) {
			throw new OperationCanceledException();
		}
		try (ZipFile zip = openArchive(archive)) {
			final List<ZipEntry> candidates = new ArrayList<>();
			ZipEntry expected = null;
			for (final Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements();) {
				if (monitor != null && monitor.isCanceled()) {
					throw new OperationCanceledException();
				}
				final ZipEntry entry = entries.nextElement();
				final List<String> segments = new ArrayList<>(List.of(entry.getName().replace('\\', '/').split("/"))); //$NON-NLS-1$
				segments.removeIf(segment -> segment.isEmpty() || ".".equals(segment)); //$NON-NLS-1$
				if (!entry.isDirectory() && segments.size() == 2 && LibraryManager.MANIFEST.equals(segments.get(1))
						&& !"..".equals(segments.get(0)) && !MACOS_METADATA_FOLDER.equals(segments.get(0))) { //$NON-NLS-1$
					candidates.add(entry);
					if (folderName.equals(segments.get(0))) {
						expected = entry;
					}
				}
			}
			if (expected == null && candidates.isEmpty()) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveWithoutManifest);
			}
			if (expected == null && candidates.size() > 1) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest);
			}
			final ZipEntry manifest = expected != null ? expected : candidates.getFirst();
			copyManifest(zip, manifest, target, monitor);
			return target;
		}
	}

	/**
	 * Copy a manifest of an archive to {@code target}: the size is limited as for a
	 * manifest download, and the file appears only if it is a readable manifest.
	 */
	private static void copyManifest(final ZipFile zip, final ZipEntry manifest, final Path target,
			final IProgressMonitor monitor) throws IOException {
		final long limit = AbstractLibraryPackageDownloader.maxMetadataBytes();
		if (manifest.getSize() > limit) {
			throw manifestTooLarge(manifest, limit);
		}
		Files.createDirectories(target.getParent());
		final Path partial = Files.createTempFile(target.getParent(), "manifest-", ".part"); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			long total = 0;
			try (InputStream in = openManifest(zip, manifest); OutputStream out = Files.newOutputStream(partial)) {
				final byte[] buffer = new byte[8192];
				int read;
				while ((read = readManifest(in, buffer)) != -1) {
					total += read;
					if (total > limit) {
						throw manifestTooLarge(manifest, limit);
					}
					if (monitor != null && monitor.isCanceled()) {
						throw new OperationCanceledException();
					}
					out.write(buffer, 0, read);
				}
			}
			if (total == 0 || loadManifest(partial) == null) {
				throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveInvalidManifest);
			}
			Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} finally {
			Files.deleteIfExists(partial);
		}
	}

	/**
	 * Open a downloaded archive. Here and in {@link #openManifest} and
	 * {@link #readManifest}, ZIP format errors are archive content problems: a
	 * ZipException for an invalid structure, compression method or compressed
	 * data, an EOFException for compressed data that ends too early. Other
	 * failures of the local file system are passed on unchanged.
	 *
	 * <p>
	 * If the file cannot be opened and is no ZIP archive at all (see
	 * {@link #isZipArchive}), for example the HTML page of a proxy, a
	 * {@link NotAZipArchiveException} is thrown instead.
	 */
	private static ZipFile openArchive(final Path archive) throws IOException {
		try {
			return new ZipFile(archive.toFile());
		} catch (final ZipException e) {
			// an IOException of isZipArchive is a local problem, reported as such, the file is not deleted
			if (!isZipArchive(archive)) {
				// e.g. the HTML page of a proxy: the next download may give the archive
				throw new NotAZipArchiveException(e);
			}
			throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged, e);
		}
	}

	/**
	 * Whether a file that cannot be opened as a ZIP archive is one nevertheless,
	 * a damaged one: it starts with the signature of a ZIP record (a local file
	 * header, the end of central directory record of an empty archive, or a
	 * spanning marker), or its last {@value #END_RECORD_SEARCH_BYTES} bytes
	 * contain the signature of the end of central directory record, as an archive
	 * with data before it, such as a self-extracting archive, does. Reads at most
	 * these bytes.
	 *
	 * @throws IOException if the file cannot be read
	 */
	private static boolean isZipArchive(final Path archive) throws IOException {
		try (SeekableByteChannel channel = Files.newByteChannel(archive)) {
			final long size = channel.size();
			final ByteBuffer start = ByteBuffer.allocate((int) Math.min(size, Integer.BYTES))
					.order(ByteOrder.LITTLE_ENDIAN);
			while (start.hasRemaining() && channel.read(start) >= 0) {
				// read the start of the file
			}
			if (start.position() == Integer.BYTES && ZIP_START_SIGNATURES.contains(Integer.valueOf(start.getInt(0)))) {
				return true;
			}
			final ByteBuffer end = ByteBuffer.allocate((int) Math.min(size, END_RECORD_SEARCH_BYTES));
			channel.position(size - end.capacity());
			while (end.hasRemaining() && channel.read(end) >= 0) {
				// read the end of the file
			}
			final byte[] bytes = end.array();
			for (int i = end.position() - Integer.BYTES; i >= 0; i--) {
				if (bytes[i] == 'P' && bytes[i + 1] == 'K' && bytes[i + 2] == 5 && bytes[i + 3] == 6) {
					return true;
				}
			}
			return false;
		}
	}

	private static InputStream openManifest(final ZipFile zip, final ZipEntry manifest) throws IOException {
		try {
			return zip.getInputStream(manifest);
		} catch (final ZipException e) {
			throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged, e);
		}
	}

	private static int readManifest(final InputStream in, final byte[] buffer) throws IOException {
		try {
			return in.read(buffer);
		} catch (final ZipException | EOFException e) {
			throw new ArchiveContentException(Messages.OnlineLibraryProvider_ArchiveDamaged, e);
		}
	}

	private static IOException manifestTooLarge(final ZipEntry manifest, final long limit) {
		return new ManifestTooLargeException(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				manifest.getName(), Long.valueOf(limit), AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY));
	}

	/**
	 * The archive has no manifest that can be used, or it is a damaged ZIP
	 * archive. The downloaded archive is invalid and deleted.
	 */
	private static final class ArchiveContentException extends IOException {
		private static final long serialVersionUID = 1L;

		/** the message with the placeholders source, library and version */
		private final String pattern;

		ArchiveContentException(final String pattern) {
			super(pattern);
			this.pattern = pattern;
		}

		ArchiveContentException(final String pattern, final IOException cause) {
			super(pattern, cause);
			this.pattern = pattern;
		}

		String format(final String source, final String symbolicName, final Version version) {
			return MessageFormat.format(pattern, source, symbolicName, version);
		}
	}

	/**
	 * The downloaded file is no ZIP archive at all, for example the HTML page of a
	 * proxy. The downloaded file is invalid and deleted.
	 */
	private static final class NotAZipArchiveException extends IOException {
		private static final long serialVersionUID = 1L;

		NotAZipArchiveException(final ZipException cause) {
			super(Messages.OnlineLibraryProvider_NotAZipArchive, cause);
		}
	}

	/**
	 * The manifest of the archive exceeds the metadata limit. The archive is not
	 * kept, but the problem is not remembered: the limit can be raised.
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
