/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *   Andrii Kozhushko - do not offer versions without a valid manifest
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ProjectScope;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.AbstractLibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.preferences.LibraryPreferenceConstants;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.eclipse.fordiac.ide.model.preferences.PreferenceProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

/**
 * A source may offer a library version as an archive without a manifest next
 * to it. The catalogue does not offer such versions and reports one warning per
 * source, or reads the manifests from the archives if the preference is set. A
 * version whose archive has no usable manifest is not offered either, an
 * invalid archive in the download folder is deleted, and an archive whose
 * content is damaged is not downloaded again in this session.
 */
class OnlineLibraryProviderManifestTest {
	// archives without a usable manifest are remembered by source for the session: see unique()
	private static final String SOURCE = "Archives only"; //$NON-NLS-1$
	private static final String OTHER_SOURCE = "Other archives only"; //$NON-NLS-1$
	private static final String BROKEN_SOURCE = "Archives without manifest"; //$NON-NLS-1$
	private static final String LIMITED_SOURCE = "Archives with a small metadata limit"; //$NON-NLS-1$
	private static final String PROJECT = "OnlineLibraryProviderManifestTest"; //$NON-NLS-1$
	private static final String TEST01 = "test01"; //$NON-NLS-1$
	private static final String TEST02 = "test02"; //$NON-NLS-1$
	private static final String V1_0_0 = "1.0.0"; //$NON-NLS-1$
	private static final String V1_1_0 = "1.1.0"; //$NON-NLS-1$
	// archives a source downloads to the download folder of the workspace
	private static final String DOWNLOADED_ARCHIVES = "OnlineLibraryProviderManifestTest"; //$NON-NLS-1$
	private static final String HTML_PAGE = "<html><body>Please sign in</body></html>"; //$NON-NLS-1$

	private Path archiveFolder;
	private String previousPreference;

	@BeforeEach
	void setup() throws IOException {
		previousPreference = preferences().get(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, null);
		deleteCachedManifests();
		archiveFolder = Files.createTempDirectory("archives"); //$NON-NLS-1$
	}

	@AfterEach
	void cleanup() throws Exception {
		if (previousPreference == null) {
			preferences().remove(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST);
		} else {
			preferences().put(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, previousPreference);
		}
		preferences().flush();
		deleteCachedManifests();
		deleteTree(archiveFolder);
		deleteTree(downloadedArchives());
	}

	private static void deleteTree(final Path root) throws IOException {
		if (!Files.exists(root)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(root)) {
			for (final Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(path);
			}
		}
	}

	@Test
	void missingManifestsGiveOneWarningPerSource() throws Exception {
		setReadArchives(false);
		final ArchivesOnly source = new ArchivesOnly();
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		final List<IStatus> warnings = Stream.of(status.getChildren())
				.filter(child -> child.getSeverity() == IStatus.WARNING).toList();
		assertEquals(1, warnings.size(), status::toString);
		assertEquals(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, SOURCE, Integer.valueOf(3)),
				warnings.getFirst().getMessage());
		// the versions are not offered, no archive is downloaded
		assertNoVersionOffered(catalogue);
		assertEquals(0, source.archiveDownloads.get());
		assertFalse(Files.exists(cachedManifest(TEST02, V1_1_0)));
	}

	@Test
	void missingManifestsGiveOneWarningForEachSource() throws Exception {
		setReadArchives(false);
		final ArchivesOnly first = new ArchivesOnly(SOURCE);
		final ArchivesOnly second = new ArchivesOnly(OTHER_SOURCE);
		final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(new LibraryPackageDownloaderProvider(
				List.of(new MockDownloaderProvider(List.of(first, second)))));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		final List<String> warnings = warnings(status);
		assertEquals(2, warnings.size(), status::toString);
		assertEquals(Set.of(
				MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, SOURCE, Integer.valueOf(3)),
				MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, OTHER_SOURCE,
						Integer.valueOf(3))),
				Set.copyOf(warnings));
		assertNoVersionOffered(catalogue);
		assertEquals(0, first.archiveDownloads.get() + second.archiveDownloads.get());
	}

	@Test
	void theArchivesAreNotReadByDefault() throws Exception {
		preferences().remove(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST);
		preferences().flush();
		assertFalse(DefaultScope.INSTANCE.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID)
				.getBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, true), "the default value"); //$NON-NLS-1$
		assertFalse(PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
				LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false, null), "the workspace"); //$NON-NLS-1$
		// a project of its own without project settings, no project of the workspace is touched
		final IProject testProject = ResourcesPlugin.getWorkspace().getRoot()
				.getProject(PROJECT + System.nanoTime());
		testProject.create(null);
		try {
			testProject.open(null);
			assertFalse(PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
					LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false, testProject),
					"a project without project settings"); //$NON-NLS-1$
			final ArchivesOnly source = new ArchivesOnly();
			final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(downloaders(source), testProject);

			final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

			assertEquals(List.of(
					MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, SOURCE, Integer.valueOf(3))),
					warnings(status), status::toString);
			assertEquals(0, source.archiveDownloads.get(), "no archive is downloaded"); //$NON-NLS-1$
			assertNoVersionOffered(catalogue);
		} finally {
			testProject.delete(true, true, null);
		}
	}

	@Test
	void readsTheManifestFromTheArchiveIfEnabled() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesOnly();
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
		assertTrue(Files.isRegularFile(cachedManifest(TEST02, V1_1_0)), "the manifest is kept in the cache"); //$NON-NLS-1$
		assertEquals(3, source.archiveDownloads.get());

		// the next refresh uses the cached manifests
		assertTrue(catalogue(source).refresh(new NullProgressMonitor(), true).getSeverity() < IStatus.WARNING);
		assertEquals(3, source.archiveDownloads.get());
	}

	@Test
	void reportsAnArchiveWithoutManifest() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveWithoutManifest,
				(name, version) -> Map.of(name + "-" + version + "/typelib/", "")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void reportsAnArchiveWithAnEmptyManifest() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveInvalidManifest,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, "")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void reportsAnArchiveWithAManifestThatCannotBeRead() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveInvalidManifest,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, "this is no manifest")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	void reportsAnArchiveWithSeveralManifests() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest,
				(name, version) -> Map.of("first/" + LibraryManager.MANIFEST, "<a/>", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						"second/" + LibraryManager.MANIFEST, "<b/>")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void rejectsAManifestAboveTheMetadataLimit() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesOnly(LIMITED_SOURCE);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = refreshWithMetadataLimit(catalogue, "16"); //$NON-NLS-1$

		final String tooLarge = MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				TEST02 + "-" + V1_1_0 + "/" + LibraryManager.MANIFEST, Long.valueOf(16), //$NON-NLS-1$ //$NON-NLS-2$
				AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed,
				LIMITED_SOURCE,
				TEST02, new Version(V1_1_0), tooLarge));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(cachedManifest(TEST02, V1_1_0)));
		assertNoPartialFiles();
	}

	@Test
	void deletesAnArchiveWithAManifestAboveTheMetadataLimitInTheDownloadFolder() throws Exception {
		setReadArchives(true);
		final String name = unique(LIMITED_SOURCE);
		// no invalid download: the archives of the test data are copied to the download folder
		final ToTheDownloadFolder source = new ToTheDownloadFolder(name, 0, (_, _) -> new byte[0]);
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = refreshWithMetadataLimit(catalogue, "16"); //$NON-NLS-1$

		final String tooLarge = MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				TEST02 + "-" + V1_1_0 + "/" + LibraryManager.MANIFEST, Long.valueOf(16), //$NON-NLS-1$ //$NON-NLS-2$
				AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, name, TEST02,
				new Version(V1_1_0), tooLarge));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(archive), "the archive in the download folder is deleted"); //$NON-NLS-1$
		assertNoPartialFiles();

		// not remembered: with the default limit the archives are read again and the versions are offered
		final IStatus retry = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(retry.getSeverity() < IStatus.WARNING, retry::toString);
		assertEquals(6, source.archiveDownloads.get());
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
	}

	@Test
	void readsTheManifestWithAMetadataLimitAboveTheIntegerRange() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesOnly(LIMITED_SOURCE);

		// 8 GiB: a limit above Integer.MAX_VALUE must not wrap around
		final IStatus status = refreshWithMetadataLimit(catalogue(source), "8589934592"); //$NON-NLS-1$

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertTrue(Files.isRegularFile(cachedManifest(TEST02, V1_1_0)));
	}

	@Test
	void theProjectSettingReadsTheArchivesIfTheWorkspaceSettingDoesNot() throws Exception {
		assertProjectSetting(false, true, true, true);
	}

	@Test
	void theProjectSettingKeepsTheArchivesIfTheWorkspaceSettingReadsThem() throws Exception {
		assertProjectSetting(true, true, false, false);
	}

	@Test
	void theWorkspaceSettingAppliesIfTheProjectSettingsAreDisabled() throws Exception {
		assertProjectSetting(true, false, false, true);
	}

	@Test
	void theProjectSettingAppliesToACatalogueSharingItsSources() throws Exception {
		assertProjectSetting(false, true, true, true, true);
	}

	@Test
	void theProjectSettingKeepsTheArchivesOfACatalogueSharingItsSources() throws Exception {
		assertProjectSetting(true, true, false, false, true);
	}

	@Test
	void reportsATruncatedArchive() throws Exception {
		// the end of the archive with its central directory is missing
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] archive = zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
							manifestText(library, version), ZipEntry.STORED);
					return Arrays.copyOf(archive, archive.length / 2);
				}));
	}

	@Test
	void reportsAManifestWithDamagedCompressedData() throws Exception {
		// the compressed manifest starts with a deflate block of the reserved type 11
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> damageManifestData(library, version,
						new byte[] { 0x07 })));
	}

	@Test
	void reportsAManifestWithTruncatedCompressedData() throws Exception {
		// the compressed manifest is a final stored block of 65535 bytes, the entry ends long before
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> damageManifestData(library, version,
						new byte[] { 0x01, (byte) 0xFF, (byte) 0xFF, 0x00, 0x00 })));
	}

	@Test
	void reportsADamagedArchiveWithDataBeforeIt() throws Exception {
		// a self-extracting stub before the archive, whose central directory has a broken signature: the file does
		// not start like a ZIP archive, but ends with the end of central directory record of one
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] zip = zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
							manifestText(library, version), ZipEntry.STORED);
					// the end of central directory record without comment is the last 22 bytes
					final ByteBuffer buffer = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN);
					assertEquals(0x06054b50, buffer.getInt(zip.length - 22));
					final int centralDirectory = buffer.getInt(zip.length - 22 + 16);
					assertEquals(0x02014b50, buffer.getInt(centralDirectory));
					zip[centralDirectory] = 'X';
					final byte[] stub = new byte[300];
					Arrays.fill(stub, (byte) 'M');
					final byte[] archive = Arrays.copyOf(stub, stub.length + zip.length);
					System.arraycopy(zip, 0, archive, stub.length, zip.length);
					return archive;
				}));
	}

	@Test
	void downloadsTheArchiveAgainIfTheDownloadedFileIsNoZipArchive() throws Exception {
		// e.g. a proxy or captive portal answers with an HTML page instead of the archive
		setReadArchives(true);
		final String name = SOURCE;
		final ArchivesOnly source = new ArchivesOnly(name) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
				// the first refresh gets 3 HTML pages, the next one the archives
				if (archiveDownloads.get() < 3) {
					archiveDownloads.incrementAndGet();
					final Path page = archiveFolder.resolve(symbolicName + "-" + preferredVersion + ".zip"); //$NON-NLS-1$ //$NON-NLS-2$
					try {
						Files.writeString(page, HTML_PAGE);
					} catch (final IOException e) {
						return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
					}
					return new DownloadResult<>(page);
				}
				return super.downloadLibrary(symbolicName, range, preferredVersion, monitor);
			}
		};

		final OnlineLibraryProvider catalogue = catalogue(source);
		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, name, TEST02,
				new Version(V1_1_0), Messages.OnlineLibraryProvider_NotAZipArchive));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(cachedManifest(TEST02, V1_1_0)));
		assertTrue(Files.exists(archiveFolder.resolve(TEST02 + "-" + V1_1_0 + ".zip")), //$NON-NLS-1$ //$NON-NLS-2$
				"a file outside the download folder is not deleted"); //$NON-NLS-1$

		// the archives are downloaded again and read
		final OnlineLibraryProvider retried = catalogue(source);
		final IStatus retry = retried.refresh(new NullProgressMonitor(), true);

		assertTrue(retry.getSeverity() < IStatus.WARNING, retry::toString);
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				retried.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
		assertEquals(6, source.archiveDownloads.get());
		assertTrue(Files.isRegularFile(cachedManifest(TEST02, V1_1_0)));
	}

	@Test
	void downloadsTheArchiveAgainAfterAFailedDownload() throws Exception {
		setReadArchives(true);
		final String name = SOURCE;
		final ArchivesOnly source = new ArchivesOnly(name) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
				// the first refresh downloads 3 archives and fails, the next one succeeds
				if (archiveDownloads.get() < 3) {
					archiveDownloads.incrementAndGet();
					return new DownloadResult<>(DownloadResult.Status.ERROR, "503 Service Unavailable"); //$NON-NLS-1$
				}
				return super.downloadLibrary(symbolicName, range, preferredVersion, monitor);
			}
		};

		final OnlineLibraryProvider catalogue = catalogue(source);
		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, name, TEST02,
				new Version(V1_1_0), "503 Service Unavailable")); //$NON-NLS-1$
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());

		final IStatus retry = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(retry.getSeverity() < IStatus.WARNING, retry::toString);
		assertEquals(6, source.archiveDownloads.get());
		assertTrue(Files.isRegularFile(cachedManifest(TEST02, V1_1_0)));
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
	}

	@Test
	void readsTheArchiveAgainIfTheDownloadedFileIsMissing() throws Exception {
		// a local file system problem, not a problem of the archive
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesOnly(SOURCE) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
				archiveDownloads.incrementAndGet();
				return new DownloadResult<>(archiveFolder.resolve("missing.zip")); //$NON-NLS-1$
			}
		};
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(IStatus.WARNING, catalogue.refresh(new NullProgressMonitor(), true).getSeverity());
		assertEquals(6, source.archiveDownloads.get());
	}

	@Test
	void offersAVersionWithADamagedArchiveOnceTheSourceOffersItsManifest() throws Exception {
		setReadArchives(true);
		final String name = unique(SOURCE);
		final ToTheDownloadFolder source = new ToTheDownloadFolder(name, 3, (library, version) -> zip(
				library + "-" + version + "/README.txt", "no manifest", ZipEntry.DEFLATED)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		final String expected = MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveWithoutManifest, name,
				TEST02, new Version(V1_1_0));
		assertWarning(status, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(archive), "the invalid archive in the download folder is deleted"); //$NON-NLS-1$
		assertFalse(Files.exists(cachedManifest(TEST02, V1_1_0)));
		assertNoPartialFiles();

		// the damaged archive is remembered: not downloaded again, the problem is reported again
		final IStatus again = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(again, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());

		// the source offers the manifests now: each refresh asks for them first, the versions are offered again
		source.offersManifests = true;
		final IStatus recovered = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(recovered.getSeverity() < IStatus.WARNING, recovered::toString);
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
	}

	@Test
	void deletesADownloadedFileThatIsNoZipArchiveInTheDownloadFolder() throws Exception {
		setReadArchives(true);
		final ToTheDownloadFolder source = new ToTheDownloadFolder(SOURCE, 3,
				(_, _) -> HTML_PAGE.getBytes(StandardCharsets.UTF_8));
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path page = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, SOURCE,
				TEST02, new Version(V1_1_0), Messages.OnlineLibraryProvider_NotAZipArchive));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(page), "the downloaded file in the download folder is deleted"); //$NON-NLS-1$
		assertNoPartialFiles();
	}

	private void assertArchiveProblem(final String pattern, final BiFunction<String, Version, Map<String, String>> entries)
			throws Exception {
		assertArchiveProblem(pattern, name -> new ArchivesWith(name, entries));
	}

	private void assertArchiveProblem(final String pattern, final Function<String, ArchivesOnly> sources)
			throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		final ArchivesOnly source = sources.apply(name);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		final String expected = MessageFormat.format(pattern, name, TEST02, new Version(V1_1_0));
		assertWarning(status, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(cachedManifest(TEST02, V1_1_0)));
		assertTrue(Files.exists(archiveFolder.resolve(TEST02 + "-" + V1_1_0 + ".zip")), //$NON-NLS-1$ //$NON-NLS-2$
				"an archive outside the download folder is not deleted"); //$NON-NLS-1$
		assertNoPartialFiles();

		// the archive is not downloaded again in this session, the problem is reported again
		final IStatus again = catalogue.refresh(new NullProgressMonitor(), true);
		assertWarning(again, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
	}

	private static String unique(final String name) {
		return name + " " + System.nanoTime(); //$NON-NLS-1$
	}

	private static void assertWarning(final IStatus status, final String expected) {
		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		assertTrue(warnings(status).contains(expected), status::toString);
	}

	private static List<String> warnings(final IStatus status) {
		return Stream.of(status.getChildren()).filter(child -> child.getSeverity() == IStatus.WARNING)
				.map(IStatus::getMessage).toList();
	}

	/** none of the versions of the sources is offered, as none has a manifest */
	private static void assertNoVersionOffered(final OnlineLibraryProvider catalogue) {
		assertTrue(catalogue.getLibrary(TEST01, new Version(V1_0_0)).isEmpty(), TEST01 + " " + V1_0_0); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST01, new Version(V1_1_0)).isEmpty(), TEST01 + " " + V1_1_0); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isEmpty(), TEST02 + " " + V1_1_0); //$NON-NLS-1$
	}

	private static String manifestText(final String library, final Version version) {
		return "<Manifest><Product Name=\"" + library + "\" SymbolicName=\"" + library + "\"><VersionInfo Version=\"" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				+ version + "\"/></Product></Manifest>"; //$NON-NLS-1$
	}

	/** an archive with one entry, compressed with the given method */
	private static byte[] zip(final String entryName, final String content, final int method) {
		final byte[] data = content.getBytes(StandardCharsets.UTF_8);
		final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			final ZipEntry entry = new ZipEntry(entryName);
			entry.setMethod(method);
			if (method == ZipEntry.STORED) {
				final CRC32 crc = new CRC32();
				crc.update(data);
				entry.setSize(data.length);
				entry.setCompressedSize(data.length);
				entry.setCrc(crc.getValue());
			}
			zip.putNextEntry(entry);
			zip.write(data);
			zip.closeEntry();
		} catch (final IOException e) {
			throw new UncheckedIOException(e);
		}
		return bytes.toByteArray();
	}

	/**
	 * An archive whose only entry is the deflated manifest of the library folder,
	 * with the start of the compressed data replaced: the central directory stays
	 * valid, the manifest fails while it is decompressed.
	 */
	private static byte[] damageManifestData(final String library, final Version version, final byte[] start) {
		final String manifest = manifestText(library, version);
		final byte[] archive = zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
				manifest, ZipEntry.DEFLATED);
		// the local header of the only entry is at 0: 30 bytes, then the name and the extra field
		final ByteBuffer header = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(0x04034b50, header.getInt(0));
		final int data = 30 + Short.toUnsignedInt(header.getShort(26)) + Short.toUnsignedInt(header.getShort(28));
		System.arraycopy(start, 0, archive, data, start.length);
		return archive;
	}

	private static IStatus refreshWithMetadataLimit(final OnlineLibraryProvider catalogue, final String limit) {
		final String previousLimit = System.getProperty(AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
		System.setProperty(AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY, limit);
		try {
			return catalogue.refresh(new NullProgressMonitor(), true);
		} finally {
			if (previousLimit == null) {
				System.clearProperty(AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
			} else {
				System.setProperty(AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY, previousLimit);
			}
		}
	}

	/** no staging file of a failed manifest copy is left in the cache */
	private static void assertNoPartialFiles() throws IOException {
		final Path folder = cachedManifest(TEST02, V1_1_0).getParent();
		if (Files.isDirectory(folder)) {
			try (Stream<Path> files = Files.list(folder)) {
				assertEquals(List.of(), files.filter(file -> file.getFileName().toString().endsWith(".part")).toList()); //$NON-NLS-1$
			}
		}
	}

	private static void assertProjectSetting(final boolean workspaceValue, final boolean projectSettingsActive,
			final boolean projectValue, final boolean readsArchives) throws Exception {
		assertProjectSetting(workspaceValue, projectSettingsActive, projectValue, readsArchives, false);
	}

	/**
	 * @param sharedSources whether the catalogue reuses the sources of another
	 *                      catalogue, as Manage Libraries does when it is opened
	 *                      from the manifest editor
	 */
	private static void assertProjectSetting(final boolean workspaceValue, final boolean projectSettingsActive,
			final boolean projectValue, final boolean readsArchives, final boolean sharedSources) throws Exception {
		setReadArchives(workspaceValue);
		// a project of its own, no project of the workspace is touched
		final IProject testProject = ResourcesPlugin.getWorkspace().getRoot()
				.getProject(PROJECT + System.nanoTime());
		testProject.create(null);
		try {
			testProject.open(null);
			final org.osgi.service.prefs.Preferences node = new ProjectScope(testProject)
					.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
			node.putBoolean(PreferenceProvider.PROJECT_STORE_ACTIVE, projectSettingsActive);
			node.putBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, projectValue);
			node.flush();
			final ArchivesOnly source = new ArchivesOnly();

			final OnlineLibraryProvider catalogue = sharedSources
					? new OnlineLibraryProvider(new OnlineLibraryProvider(downloaders(source)), testProject)
					: new OnlineLibraryProvider(downloaders(source), testProject);
			final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

			if (readsArchives) {
				assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
				assertEquals(3, source.archiveDownloads.get());
			} else {
				assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
				assertEquals(0, source.archiveDownloads.get());
			}
		} finally {
			testProject.delete(true, true, null);
		}
	}

	private static OnlineLibraryProvider catalogue(final MockEndpoint endpoint) {
		return new OnlineLibraryProvider(downloaders(endpoint));
	}

	private static LibraryPackageDownloaderProvider downloaders(final MockEndpoint endpoint) {
		return new LibraryPackageDownloaderProvider(List.of(new MockDownloaderProvider(List.of(endpoint))));
	}

	private static org.osgi.service.prefs.Preferences preferences() {
		return InstanceScope.INSTANCE.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
	}

	private static void setReadArchives(final boolean value) throws Exception {
		preferences().putBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, value);
		preferences().flush();
	}

	private static Path downloadedArchives() {
		return LibraryTestFixtures.getDownloadFolder().resolve(DOWNLOADED_ARCHIVES);
	}

	private static Path downloadedArchive(final String symbolicName, final Version version) {
		return downloadedArchives().resolve(symbolicName + "-" + version + ".zip"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static Path cachedManifest(final String symbolicName, final String version) {
		return LibraryTestFixtures.getDownloadFolder().resolve(symbolicName + "-" + version) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
	}

	/**
	 * Removes the manifests this test caches and their folders if nothing else is
	 * in them: another test expects that no download folder of test02 exists.
	 */
	private static void deleteCachedManifests() throws IOException {
		for (final String[] version : new String[][] { { TEST01, V1_0_0 }, { TEST01, V1_1_0 }, { TEST02, V1_1_0 } }) {
			final Path manifest = cachedManifest(version[0], version[1]);
			Files.deleteIfExists(manifest);
			try (Stream<Path> content = Files.exists(manifest.getParent()) ? Files.list(manifest.getParent())
					: Stream.empty()) {
				if (content.findAny().isEmpty()) {
					Files.deleteIfExists(manifest.getParent());
				}
			}
		}
	}

	/**
	 * Offers archives of the test data, but no manifests next to them, unless
	 * {@link #offersManifests} is set.
	 */
	private static class ArchivesOnly extends MockEndpoint {
		final AtomicInteger archiveDownloads = new AtomicInteger();
		volatile boolean offersManifests;

		ArchivesOnly() {
			this(SOURCE);
		}

		ArchivesOnly(final String name) {
			super(name, Map.of(TEST01, List.of(V1_0_0, V1_1_0), TEST02, List.of(V1_1_0)));
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
			archiveDownloads.incrementAndGet();
			return super.downloadLibrary(symbolicName, range, preferredVersion, monitor);
		}

		@Override
		public DownloadResult<Path> downloadManifest(final String symbolicName, final Version version,
				final IProgressMonitor monitor) throws OperationCanceledException {
			if (offersManifests) {
				return super.downloadManifest(symbolicName, version, monitor);
			}
			return new DownloadResult<>(DownloadResult.Status.NOT_FOUND, "404 Not Found"); //$NON-NLS-1$
		}
	}

	/**
	 * Downloads the archives to the download folder, as a library source does:
	 * the first downloads give the given bytes, the next ones the archives of the
	 * test data.
	 */
	private static class ToTheDownloadFolder extends ArchivesOnly {
		private final int invalidDownloads;
		private final BiFunction<String, Version, byte[]> content;

		ToTheDownloadFolder(final String name, final int invalidDownloads,
				final BiFunction<String, Version, byte[]> content) {
			super(name);
			this.invalidDownloads = invalidDownloads;
			this.content = content;
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
			final Path target = downloadedArchive(symbolicName, preferredVersion);
			try {
				Files.createDirectories(target.getParent());
				if (archiveDownloads.get() < invalidDownloads) {
					archiveDownloads.incrementAndGet();
					Files.write(target, content.apply(symbolicName, preferredVersion));
				} else {
					final DownloadResult<Path> archive = super.downloadLibrary(symbolicName, range, preferredVersion,
							monitor);
					if (archive.status() != DownloadResult.Status.OK) {
						return archive;
					}
					Files.copy(archive.result(), target, StandardCopyOption.REPLACE_EXISTING);
				}
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			return new DownloadResult<>(target);
		}
	}

	/** Offers archives with the given entries (entry name to content). */
	private class ArchivesWith extends ArchivesOnly {
		private final BiFunction<String, Version, Map<String, String>> entries;

		ArchivesWith(final String name, final BiFunction<String, Version, Map<String, String>> entries) {
			super(name);
			this.entries = entries;
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
			archiveDownloads.incrementAndGet();
			final Path archive = archiveFolder.resolve(symbolicName + "-" + preferredVersion + ".zip"); //$NON-NLS-1$ //$NON-NLS-2$
			try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
				for (final var entry : entries.apply(symbolicName, preferredVersion).entrySet()) {
					zip.putNextEntry(new ZipEntry(entry.getKey()));
					zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
					zip.closeEntry();
				}
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			return new DownloadResult<>(archive);
		}
	}

	/** Offers the given bytes as archives. */
	private class ArchiveBytes extends ArchivesOnly {
		private final BiFunction<String, Version, byte[]> content;

		ArchiveBytes(final String name, final BiFunction<String, Version, byte[]> content) {
			super(name);
			this.content = content;
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
			archiveDownloads.incrementAndGet();
			final Path archive = archiveFolder.resolve(symbolicName + "-" + preferredVersion + ".zip"); //$NON-NLS-1$ //$NON-NLS-2$
			try {
				Files.write(archive, content.apply(symbolicName, preferredVersion));
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			return new DownloadResult<>(archive);
		}
	}
}
