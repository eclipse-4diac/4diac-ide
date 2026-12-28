/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH, Osoft e.U., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner - initial API and implementation and/or initial documentation
 *   Michael Oberlehner - fix version selection and provide fixture manifests
 *   Michael Oberlehner - count the instances created by the extension registry
 *   Andrii Kozhushko - test hooks for failing, cancelling and misdelivering sources
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IExecutableExtension;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.core.runtime.URIUtil;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.osgi.framework.Bundle;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

/**
 * Library package downloader serving the library archives in the {@code data}
 * folder of this test bundle.
 */
public class MockDownloader implements ILibraryPackageDownloader, IExecutableExtension {
	// The extension registry creates a new downloader instance for every lookup,
	// so the activation state has to be shared between all instances.
	private static final AtomicBoolean ACTIVE = new AtomicBoolean(false);
	// one instance per lookup of the library sources
	private static final AtomicInteger REGISTRY_INSTANCES = new AtomicInteger();
	// Test hooks by source name, static like the activation state: the registry
	// creates new instances.
	private static final Set<String> HIDDEN_CATALOGUES = ConcurrentHashMap.newKeySet();
	private static final Set<String> FAILING_ARCHIVES = ConcurrentHashMap.newKeySet();
	private static final Set<String> CANCELLING_ARCHIVES = ConcurrentHashMap.newKeySet();
	private static final Map<String, Path> DELIVERED_ARCHIVES = new ConcurrentHashMap<>();
	private static final Map<String, ArchiveHook> ARCHIVE_HOOKS = new ConcurrentHashMap<>();

	private static final String BUNDLE_ID = "org.eclipse.fordiac.ide.test.library"; //$NON-NLS-1$
	private static final String FORMAT_STRING = "data/%s-%s.zip"; //$NON-NLS-1$
	private static final String MANIFEST_DIRECTORY_PREFIX = "fordiac-mock-manifests"; //$NON-NLS-1$

	@SuppressWarnings("nls")
	private static final Map<String, List<String>> ARCHIVES = Map.ofEntries(
			Map.entry("test01", List.of("1.0.0", "1.1.0", "1.5.0", "2.0.0")),
			Map.entry("test02", List.of("1.0.0", "1.1.0")), Map.entry("test03", List.of("1.0.0", "1.1.0")),
			Map.entry("test04", List.of("1.0.0", "1.1.0")), Map.entry("test05", List.of("1.0.0")),
			Map.entry("test06", List.of("1.0.0")), Map.entry("test07", List.of("1.0.0")));

	private static Path manifestDirectory;

	private final VersionComparator versionComparator = new VersionComparator();

	private final Map<String, List<String>> archiveMap;

	public MockDownloader() {
		this(ARCHIVES);
	}

	/**
	 * Creates a downloader serving only some of the test archives.
	 *
	 * @param archiveMap the served versions by symbolic name, all of them have to
	 *                   exist in the {@code data} folder
	 */
	protected MockDownloader(final Map<String, List<String>> archiveMap) {
		this.archiveMap = Map.copyOf(archiveMap);
	}

	@Override
	public void setInitializationData(final IConfigurationElement config, final String propertyName, final Object data) {
		REGISTRY_INSTANCES.incrementAndGet();
	}

	/**
	 * Returns how often the extension registry created this downloader, i.e. how
	 * often the library sources were looked up.
	 *
	 * @return the number of instances created so far
	 */
	public static int getRegistryInstances() {
		return REGISTRY_INSTANCES.get();
	}

	/**
	 * Lets the source of the given name list nothing and offer no archives, as a
	 * source that does not know the libraries.
	 *
	 * @param sourceName the name of the source
	 */
	public static void hideCatalogue(final String sourceName) {
		HIDDEN_CATALOGUES.add(sourceName);
	}

	/**
	 * Lets the source of the given name fail every archive download, while it still
	 * lists its libraries.
	 *
	 * @param sourceName the name of the source
	 */
	public static void failArchives(final String sourceName) {
		FAILING_ARCHIVES.add(sourceName);
	}

	/**
	 * Lets the source of the given name cancel the monitor of every archive
	 * download and report an error, as a download that is interrupted by the user.
	 *
	 * @param sourceName the name of the source
	 */
	public static void cancelArchives(final String sourceName) {
		CANCELLING_ARCHIVES.add(sourceName);
	}

	/**
	 * Lets the source of the given name deliver another archive than the one it
	 * lists for a library version, as a source that serves the wrong file.
	 *
	 * @param sourceName   the name of the source
	 * @param symbolicName the symbolic name of the listed library
	 * @param version      the listed version
	 * @param archive      the archive that is delivered instead
	 */
	public static void deliverArchive(final String sourceName, final String symbolicName, final String version,
			final Path archive) {
		DELIVERED_ARCHIVES.put(deliveredKey(sourceName, symbolicName, version), archive);
	}

	/**
	 * Lets the source of the given name hand an archive it found to a hook, which
	 * returns the file that is the result of the download: it can copy the archive
	 * to the download folder, as a source does, and wait before it returns.
	 *
	 * @param sourceName the name of the source
	 * @param hook       the hook
	 */
	public static void onArchive(final String sourceName, final ArchiveHook hook) {
		ARCHIVE_HOOKS.put(sourceName, hook);
	}

	/**
	 * Undoes {@link #hideCatalogue}, {@link #failArchives},
	 * {@link #cancelArchives}, {@link #deliverArchive} and {@link #onArchive} for
	 * all sources.
	 */
	public static void resetHooks() {
		HIDDEN_CATALOGUES.clear();
		FAILING_ARCHIVES.clear();
		CANCELLING_ARCHIVES.clear();
		DELIVERED_ARCHIVES.clear();
		ARCHIVE_HOOKS.clear();
	}

	private static String deliveredKey(final String sourceName, final String symbolicName, final String version) {
		return sourceName + "/" + symbolicName + "-" + version; //$NON-NLS-1$ //$NON-NLS-2$
	}

	/** Takes the archive of a download and returns the file that is the result. */
	@FunctionalInterface
	public interface ArchiveHook {
		Path apply(String symbolicName, Version version, Path archive) throws IOException, InterruptedException;
	}

	@Override
	public String getName() {
		return "Mock"; //$NON-NLS-1$
	}

	@Override
	public DownloadResult<List<String>> availableLibraries(final IProgressMonitor monitor)
			throws OperationCanceledException {
		return new DownloadResult<>(List.copyOf(archiveMap.keySet()));
	}

	@Override
	public DownloadResult<List<String>> availableVersions(final String symbolicName, final IProgressMonitor monitor)
			throws OperationCanceledException {
		if (HIDDEN_CATALOGUES.contains(getName())) {
			return new DownloadResult<>(Collections.emptyList());
		}
		return new DownloadResult<>(archiveMap.getOrDefault(symbolicName, Collections.emptyList()));
	}

	@Override
	public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
			final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
		final SubMonitor progress = SubMonitor.convert(monitor, "", 2); //$NON-NLS-1$
		if (HIDDEN_CATALOGUES.contains(getName()) || !archiveMap.containsKey(symbolicName)) {
			return new DownloadResult<>(DownloadResult.Status.NOT_FOUND, Messages.Library_Not_Found);
		}
		final List<String> candidates = availableVersions(symbolicName, progress.split(1)).result().stream()
				.filter(version -> range == null || VersionComparator.contains(range, version))
				.sorted(versionComparator).toList();
		if (candidates.isEmpty()) {
			return new DownloadResult<>(DownloadResult.Status.NOT_FOUND, Messages.Version_Not_Found);
		}
		// the preferred version is only used if it is contained in the range
		final String version = candidates.stream().filter(
				candidate -> preferredVersion != null && preferredVersion.compareTo(new Version(candidate)) == 0)
				.findFirst().orElse(candidates.getLast());
		progress.worked(1);
		if (CANCELLING_ARCHIVES.contains(getName())) {
			monitor.setCanceled(true);
			return new DownloadResult<>(DownloadResult.Status.ERROR,
					MessageFormat.format(Messages.Archive_Not_Accessible, symbolicName + "-" + version, //$NON-NLS-1$
							"download cancelled")); //$NON-NLS-1$
		}
		if (FAILING_ARCHIVES.contains(getName())) {
			return new DownloadResult<>(DownloadResult.Status.ERROR,
					MessageFormat.format(Messages.Archive_Not_Accessible, symbolicName + "-" + version, //$NON-NLS-1$
							"download failed")); //$NON-NLS-1$
		}
		final Path delivered = DELIVERED_ARCHIVES.get(deliveredKey(getName(), symbolicName, version));
		final DownloadResult<Path> archive = delivered != null ? new DownloadResult<>(delivered)
				: findArchive(symbolicName, version);
		final ArchiveHook hook = ARCHIVE_HOOKS.get(getName());
		if (hook == null || archive.status() != DownloadResult.Status.OK) {
			return archive;
		}
		try {
			return new DownloadResult<>(hook.apply(symbolicName, new Version(version), archive.result()));
		} catch (final IOException e) {
			return new DownloadResult<>(DownloadResult.Status.ERROR, MessageFormat
					.format(Messages.Archive_Not_Accessible, symbolicName + "-" + version, e.getMessage())); //$NON-NLS-1$
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new OperationCanceledException();
		}
	}

	@Override
	public DownloadResult<Path> downloadManifest(final String symbolicName, final Version version,
			final IProgressMonitor monitor) throws OperationCanceledException {
		final List<String> versions = archiveMap.get(symbolicName);
		if (versions == null) {
			return new DownloadResult<>(DownloadResult.Status.NOT_FOUND, Messages.Library_Not_Found);
		}
		final String archiveVersion = versions.stream()
				.filter(candidate -> version != null && version.compareTo(new Version(candidate)) == 0).findFirst()
				.orElse(null);
		if (archiveVersion == null) {
			return new DownloadResult<>(DownloadResult.Status.NOT_FOUND, Messages.Version_Not_Found);
		}
		final DownloadResult<Path> archive = findArchive(symbolicName, archiveVersion);
		if (archive.status() != DownloadResult.Status.OK) {
			return archive;
		}
		return extractManifest(archive.result(), symbolicName + "-" + archiveVersion); //$NON-NLS-1$
	}

	@Override
	public boolean isActive() {
		return ACTIVE.get();
	}

	@Override
	public void setActive(final boolean active) {
		ACTIVE.set(active);
	}

	@Override
	public DownloadResult<Map<String, List<String>>> availableLibrariesAndVersions(final IProgressMonitor monitor)
			throws OperationCanceledException {
		return new DownloadResult<>(archiveMap);
	}

	/**
	 * Deletes the manifests extracted by {@link #downloadManifest}.
	 *
	 * @throws IOException if a manifest cannot be deleted
	 */
	public static synchronized void cleanUp() throws IOException {
		if (manifestDirectory == null) {
			return;
		}
		try (Stream<Path> paths = Files.walk(manifestDirectory)) {
			for (final Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
		manifestDirectory = null;
	}

	private static DownloadResult<Path> findArchive(final String symbolicName, final String version) {
		final String archive = String.format(FORMAT_STRING, symbolicName, version);
		final Bundle bundle = Platform.getBundle(BUNDLE_ID);
		final URL url = FileLocator.find(bundle, new org.eclipse.core.runtime.Path(archive));
		if (url == null) {
			return new DownloadResult<>(DownloadResult.Status.ERROR,
					MessageFormat.format(Messages.Archive_Not_Found, archive));
		}
		try {
			return new DownloadResult<>(Paths.get(URIUtil.toURI(FileLocator.toFileURL(url))));
		} catch (final IOException | URISyntaxException e) {
			return new DownloadResult<>(DownloadResult.Status.ERROR,
					MessageFormat.format(Messages.Archive_Not_Accessible, archive, e.getMessage()));
		}
	}

	private static DownloadResult<Path> extractManifest(final Path archive, final String libraryFolder) {
		// extract to a temporary directory instead of the workspace download folder,
		// where OnlineLibraryProvider would pick it up as a cached manifest
		try (ZipFile zipFile = new ZipFile(archive.toFile())) {
			final ZipEntry entry = zipFile.getEntry(libraryFolder + "/" + LibraryManager.MANIFEST); //$NON-NLS-1$
			if (entry == null) {
				return new DownloadResult<>(DownloadResult.Status.ERROR,
						MessageFormat.format(Messages.Manifest_Not_Found, archive.getFileName()));
			}
			final Path manifest = getManifestDirectory().resolve(libraryFolder).resolve(LibraryManager.MANIFEST);
			Files.createDirectories(manifest.getParent());
			try (InputStream input = zipFile.getInputStream(entry)) {
				Files.copy(input, manifest, StandardCopyOption.REPLACE_EXISTING);
			}
			return new DownloadResult<>(manifest);
		} catch (final IOException e) {
			return new DownloadResult<>(DownloadResult.Status.ERROR,
					MessageFormat.format(Messages.Manifest_Not_Accessible, archive.getFileName(), e.getMessage()));
		}
	}

	private static synchronized Path getManifestDirectory() throws IOException {
		if (manifestDirectory == null) {
			manifestDirectory = Files.createTempDirectory(MANIFEST_DIRECTORY_PREFIX);
		}
		return manifestDirectory;
	}
}
