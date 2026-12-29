/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH, Osoft e.U.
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
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.provider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.library.Required;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySourceStore;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

public class OnlineLibraryProvider extends AbstractLibraryProvider {

	private final AtomicReference<Map<String, List<LibraryDescriptor>>> availableLibs = new AtomicReference<>(Map.of());
	private final LibraryPackageDownloaderProvider downloaderProvider;
	private final OnlineLibraryProvider sharedSources;
	// the library sources of the last refresh, guarded by this
	private LibraryPackageDownloaderProvider.Result lastSources;
	private long lastSourcesRevision;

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
		final MultiStatus status = new MultiStatus(PLUGIN_ID, IStatus.OK, "Download versions status"); //$NON-NLS-1$
		boolean sourceConfigured = false;
		final long revision = HttpLibrarySourceStore.revision();
		final var sources = lookUpSources();
		lastSources = sources;
		lastSourcesRevision = revision;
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
				// a version offered by several sources is listed once per source, in lookup order
				toLibraryDescriptors(downloadResult.result(), fetchDependencies, downloader, monitor, status)
						.forEach((symbolicName, descriptors) -> refreshedLibs
								.computeIfAbsent(symbolicName, _ -> new ArrayList<>()).addAll(descriptors));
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
		return lastSourcesRevision == HttpLibrarySourceStore.revision() ? lastSources : null;
	}

	private static Map<String, List<LibraryDescriptor>> toLibraryDescriptors(final Map<String, List<String>> versions,
			final boolean fetchDependencies, final ILibraryPackageDownloader downloader, final IProgressMonitor monitor,
			final MultiStatus status) {
		final Map<String, List<LibraryDescriptor>> descriptors = new HashMap<>();
		for (final Map.Entry<String, List<String>> library : versions.entrySet()) {
			final List<LibraryDescriptor> offered = new ArrayList<>();
			for (final String version : library.getValue()) {
				toLibraryDescriptor(library.getKey(), version, fetchDependencies, downloader, monitor, status)
						.ifPresent(offered::add);
			}
			descriptors.put(library.getKey(), Collections.unmodifiableList(offered));
		}
		return descriptors;
	}

	/**
	 * Describes one version offered by the downloader. Nothing is returned for a
	 * version that cannot be parsed or whose manifest has an invalid dependency
	 * range.
	 */
	private static Optional<LibraryDescriptor> toLibraryDescriptor(final String symbolicName, final String version,
			final boolean fetchDependencies, final ILibraryPackageDownloader downloader, final IProgressMonitor monitor,
			final MultiStatus status) {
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
		// Catalogues sharing a downloader download and read the same manifest files. Only one of them does so at a
		// time, the others then find the manifest in the download folder.
		synchronized (downloader) {
			// null if the manifest has an invalid dependency range, the error is already reported
			dependencies = getDependencies(downloader, symbolicName, parsedVersion, monitor, status);
		}
		return Optional.ofNullable(dependencies)
				.map(required -> new LibraryDescriptor(symbolicName, parsedVersion, required));
	}

	private static Map<String, VersionRange> getDependencies(final ILibraryPackageDownloader downloader,
			final String symbolicName, final Version version, final IProgressMonitor monitor,
			final MultiStatus status) {

		Path manifestPath = getCachedManifestPath(symbolicName, version);
		if (manifestPath == null) {
			final DownloadResult<Path> result = downloader.downloadManifest(symbolicName, version, monitor);

			if (result.status() != DownloadResult.Status.OK) {
				status.add(Status.error(MessageFormat.format("{0}: Failed to download manifest for {1} {2}: {3}", //$NON-NLS-1$
						downloader.getName(), symbolicName, version, result.message())));
				return Collections.emptyMap();
			}
			manifestPath = result.result();
		}

		final Manifest manifest = ManifestHelper.getManifest(manifestPath);

		final Map<String, VersionRange> dependencies = new HashMap<>();
		if (manifest != null && manifest.getDependencies() != null) {
			for (final Required req : manifest.getDependencies().getRequired()) {
				try {
					dependencies.put(req.getSymbolicName(), VersionComparator.parseVersionRange(req.getVersion()));
				} catch (final IllegalArgumentException e) {
					status.add(Status.error(MessageFormat.format(Messages.OnlineLibraryProvider_InvalidDependencyRange,
							downloader.getName(), symbolicName, version, req.getSymbolicName(), req.getVersion())));
					return null;
				}
			}
		}

		return dependencies;
	}

	private static Path getCachedManifestPath(final String symbolicName, final Version version) {
		final Path cachedManifest = ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toPath()
				.resolve(LibraryManager.PACKAGE_DOWNLOAD_DIRECTORY).resolve(symbolicName + "-" + version) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
		return Files.isRegularFile(cachedManifest) ? cachedManifest : null;
	}

	@Override
	protected Map<String, List<LibraryDescriptor>> getLibraryLookup() {
		return availableLibs.get();
	}
}
