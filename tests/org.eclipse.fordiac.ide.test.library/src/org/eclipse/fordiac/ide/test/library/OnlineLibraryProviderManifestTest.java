/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Anthropic Claude.
 * The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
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
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.internal.ReceivedBytes;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.preferences.LibraryPreferenceConstants;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.eclipse.fordiac.ide.model.preferences.PreferenceProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

import com.sun.net.httpserver.HttpServer;

/**
 * A source may offer a library version as an archive without a manifest next to
 * it. The catalogue does not offer such versions and reports one warning per
 * source, or reads the manifests from the archives if the preference is set. A
 * version whose archive has no usable manifest (none, several, damaged, of
 * another library or version, or with an unusable dependency) is not offered
 * either, an invalid archive in the download folder is deleted, and an archive
 * whose content is damaged is not downloaded again in this session. An archive
 * in the download folder is also deleted once its manifest was read.
 */
class OnlineLibraryProviderManifestTest {
	// archives without a usable manifest are remembered by source for the session:
	// see unique()
	private static final String SOURCE = "Archives only"; //$NON-NLS-1$
	private static final String OTHER_SOURCE = "Other archives only"; //$NON-NLS-1$
	private static final String BROKEN_SOURCE = "Archives without manifest"; //$NON-NLS-1$
	/**
	 * the length of the end of central directory record of an archive without
	 * comment
	 */
	private static final int END_RECORD_BYTES = 22;
	private static final String LIMITED_SOURCE = "Archives with a small metadata limit"; //$NON-NLS-1$
	private static final String PROJECT = "OnlineLibraryProviderManifestTest"; //$NON-NLS-1$
	private static final String TEST01 = "test01"; //$NON-NLS-1$
	private static final String TEST02 = "test02"; //$NON-NLS-1$
	private static final String V1_0_0 = "1.0.0"; //$NON-NLS-1$
	private static final String V1_1_0 = "1.1.0"; //$NON-NLS-1$
	// archives a source downloads to the download folder of the workspace
	private static final String DOWNLOADED_ARCHIVES = "OnlineLibraryProviderManifestTest"; //$NON-NLS-1$
	// the limits for reading the manifest of an archive: entries and MiB of content
	private static final int MAX_ENTRIES = 50_000;
	private static final long MAX_CONTENT_MIB = 256;
	private static final Map<String, List<String>> TEST02_ONLY = Map.of(TEST02, List.of(V1_1_0));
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
	void missingManifestsGiveOneWarningForEachSource() throws Exception {
		setReadArchives(false);
		// the sources offer different versions: a version of several sources is
		// described by the first one only
		final ArchivesOnly first = new ArchivesOnly(SOURCE);
		final ArchivesOnly second = new ArchivesOnly(OTHER_SOURCE,
				Map.of(TEST01, List.of("1.5.0"), TEST02, List.of(V1_0_0))); //$NON-NLS-1$
		final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(
				new LibraryPackageDownloaderProvider(List.of(new MockDownloaderProvider(List.of(first, second)))));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		final List<String> warnings = warnings(status);
		assertEquals(2, warnings.size(), status::toString);
		assertEquals(Set.of(
				MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, SOURCE, Integer.valueOf(3)),
				MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, OTHER_SOURCE,
						Integer.valueOf(2))),
				Set.copyOf(warnings));
		assertNoVersionOffered(catalogue);
		assertEquals(0, first.archiveDownloads.get() + second.archiveDownloads.get());
	}

	@Test
	void asksOnlyTheFirstSourceForAVersionOfSeveralSources() throws Exception {
		setReadArchives(false);
		final ArchivesOnly first = new ArchivesOnly(SOURCE);
		final ArchivesOnly second = new ArchivesOnly(OTHER_SOURCE);
		final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(
				new LibraryPackageDownloaderProvider(List.of(new MockDownloaderProvider(List.of(first, second)))));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		// the installation uses the first source: the versions of the second one are
		// not offered instead
		assertEquals(List
				.of(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, SOURCE, Integer.valueOf(3))),
				warnings(status), status::toString);
		assertNoVersionOffered(catalogue);
	}

	@Test
	void doesNotReadTheArchiveOfASecondSourceIfTheFirstOneHasNoManifest() throws Exception {
		setReadArchives(true);
		final ArchivesOnly first = new ArchivesWith(unique(SOURCE),
				(name, version) -> ordered(name + "-" + version + "/typelib/", "")); //$NON-NLS-1$ //$NON-NLS-2$
		final ArchivesOnly second = new ArchivesOnly(unique(OTHER_SOURCE));
		final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(
				new LibraryPackageDownloaderProvider(List.of(new MockDownloaderProvider(List.of(first, second)))));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		assertEquals(3, warnings(status).size(), status::toString);
		assertNoVersionOffered(catalogue);
		assertEquals(3, first.archiveDownloads.get());
		assertEquals(0, second.archiveDownloads.get(), "the second source is not used for the installation"); //$NON-NLS-1$
	}

	@Test
	void theArchivesAreNotReadByDefault() throws Exception {
		preferences().remove(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST);
		preferences().flush();
		assertFalse(DefaultScope.INSTANCE.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID)
				.getBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, true), "the default value"); //$NON-NLS-1$
		assertFalse(PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
				LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false, null), "the workspace"); //$NON-NLS-1$
		// a project of its own without project settings, no project of the workspace is
		// touched
		final IProject testProject = ResourcesPlugin.getWorkspace().getRoot().getProject(PROJECT + System.nanoTime());
		testProject.create(null);
		try {
			testProject.open(null);
			assertFalse(
					PreferenceProvider.getBoolean(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID,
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
		assertCachedManifest();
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
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, "this is no manifest")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void reportsAnArchiveWithSeveralManifests() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest,
				(name, version) -> Map.of("first/" + LibraryManager.MANIFEST, "<a/>", //$NON-NLS-1$ //$NON-NLS-2$
						"second/" + LibraryManager.MANIFEST, "<b/>")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void reportsAnArchiveWithABlankDependencyRange() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveInvalidDependency,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version, "<Required SymbolicName=\"test01\" Version=\"\"/>"))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWithADependencyWithoutRange() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveInvalidDependency,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version, "<Required SymbolicName=\"test01\"/>"))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWithADependencyWithoutSymbolicName() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveInvalidDependency,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version, "<Required Version=\"[1.0.0-2.0.0)\"/>"))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWithADependencyWithAnInvalidSymbolicName() throws Exception {
		assertArchiveProblem(source -> source + ": The manifest in the archive of test02 1.1.0 has a dependency " //$NON-NLS-1$
				+ "with a missing or invalid symbolic name or version range, the version is not offered.", //$NON-NLS-1$
				source -> new ArchivesWith(source,
						(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
								manifestText(name, version,
										"<Required SymbolicName=\"1test01\" Version=\"[1.0.0-2.0.0)\"/>")))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWithAnInvalidDependencyRange() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveInvalidDependency,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version, "<Required SymbolicName=\"test01\" Version=\"[1.0.0-2.0.0\"/>"))); //$NON-NLS-1$
	}

	@Test
	void deletesAnArchiveWithAnInvalidDependencyInTheDownloadFolder() throws Exception {
		setReadArchives(true);
		final ToTheDownloadFolder source = new ToTheDownloadFolder(unique(BROKEN_SOURCE), 3,
				(library, version) -> zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(library, version, "<Required Version=\"1.0.0\"/>"), ZipEntry.DEFLATED)); //$NON-NLS-1$
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveInvalidDependency,
				source.getName(), TEST02, new Version(V1_1_0)));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(archive), "the archive in the download folder is deleted"); //$NON-NLS-1$
		assertNoCachedManifest();
		assertNoPartialFiles();

		// the problem is remembered: the archive is not downloaded again in this
		// session
		assertWarning(catalogue.refresh(new NullProgressMonitor(), true),
				MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveInvalidDependency, source.getName(), TEST02,
						new Version(V1_1_0)));
		assertEquals(3, source.archiveDownloads.get());
	}

	@Test
	void reportsAnArchiveWhoseManifestIsOfAnotherLibrary() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText("other" + name, version))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWhoseManifestIsOfAnotherVersion() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, new Version(9, 9, 9))));
	}

	@Test
	void reportsAnArchiveWhoseOnlyManifestIsOfAnotherLibrary() throws Exception {
		// the only folder with a manifest is accepted as the library folder, if the
		// manifest is the library's
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary,
				(name, version) -> Map.of("other-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText("other", version))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWhoseManifestHasNoProduct() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary,
				(name, version) -> Map.of(name + "-" + version + "/" + LibraryManager.MANIFEST, "<Manifest/>")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void readsTheOnlyManifestOfAFolderWithAnotherNameIfItIsTheLibrarys() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesWith(unique(SOURCE),
				(name, version) -> Map.of("renamed/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
		assertCachedManifest();
	}

	@Test
	void deletesAnArchiveWhoseManifestIsOfAnotherLibraryInTheDownloadFolder() throws Exception {
		setReadArchives(true);
		final ToTheDownloadFolder source = new ToTheDownloadFolder(unique(BROKEN_SOURCE), 3,
				(library, version) -> zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText("other", version), ZipEntry.DEFLATED)); //$NON-NLS-1$
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary,
				source.getName(), TEST02, new Version(V1_1_0)));
		assertNoVersionOffered(catalogue);
		assertFalse(Files.exists(archive), "the archive in the download folder is deleted"); //$NON-NLS-1$
		assertNoCachedManifest();
		assertNoPartialFiles();

		// the problem is remembered: the archive is not downloaded again in this
		// session
		assertWarning(catalogue.refresh(new NullProgressMonitor(), true),
				MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveManifestOfOtherLibrary, source.getName(),
						TEST02, new Version(V1_1_0)));
		assertEquals(3, source.archiveDownloads.get());
	}

	@Test
	void reportsAnArchiveWithSeveralManifestsInTheLibraryFolder() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest, name -> new ArchiveBytes(name,
				(library, version) -> zipWithTwoManifestsInTheLibraryFolder(library, version)));
	}

	@Test
	void reportsAnArchiveWithAnotherManifestOutsideTheLibraryFolder() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), "extra/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWithManifestsThatDifferInCaseOnly() throws Exception {
		// the installation overwrites the one manifest with the other on a
		// case-insensitive file system
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), name + "-" + version + "/" + LibraryManager.MANIFEST.toLowerCase(), //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version)));
	}

	@Test
	void reportsAnArchiveWhoseOnlyManifestDiffersInCase() throws Exception {
		// the import looks for the exact name on a case-sensitive file system
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveWithoutManifest,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST.toLowerCase(), //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version)));
	}

	@Test
	void reportsAnArchiveWithAnotherManifestInAFolderOfTheLibrary() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveAmbiguousManifest,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), name + "-" + version + "/typelib/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version)));
	}

	@Test
	void reportsAnArchiveWhoseOnlyManifestIsNotInTheLibraryFolder() throws Exception {
		// the library folder is the folder of the first entry, as the installation
		// takes it
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOutsideLibraryFolder,
				(name, version) -> ordered(name + "-" + version + "/typelib/a.txt", "a", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						"other/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWhoseManifestIsAtTheRoot() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOutsideLibraryFolder,
				(name, version) -> ordered(LibraryManager.MANIFEST, manifestText(name, version)));
	}

	@Test
	void reportsAnArchiveWhoseManifestHasAParentSegmentInItsPath() throws Exception {
		// the installation rejects the entry, so the version must not be offered with
		// the folder ".." as its library folder
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName,
				(name, version) -> ordered("../" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$
	}

	@Test
	void reportsAnArchiveWithAParentSegmentInTheNameOfAnotherEntry() throws Exception {
		// the installation rejects the whole archive, wherever the entry is
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), name + "-" + version + "/../other/a.txt", "a")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void reportsAnArchiveWithABackslashParentSegmentInTheNameOfAnEntry() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), name + "-" + version + "\\..\\a.txt", "a")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void reportsAnArchiveWithAnAbsoluteEntryName() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), "/" + name + "-" + version + "/a.txt", "a")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	void reportsAnArchiveWithAnEntryNameWithADriveLetter() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), "C:/" + name + "-" + version + "/a.txt", "a")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	void reportsAnArchiveWithAnEntryThatIsOnlyAParentSegment() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveUnsafeEntryName,
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), "..", "a")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void readsAnArchiveWithoutEntriesOfFolders() throws Exception {
		// the folder of the library is the folder of the first entry, also if no entry
		// stands for the folder itself
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesWith(unique(SOURCE),
				(name, version) -> ordered(name + "-" + version + "/typelib/a.txt", "a", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						name + "-" + version + "/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$ //$NON-NLS-2$
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
		assertCachedManifest();
	}

	@Test
	void ignoresTheMetadataFolderOfMacOs() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesWith(unique(SOURCE),
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version), "__MACOSX/" + name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						"metadata")); //$NON-NLS-1$
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
	}

	@Test
	void takesTheLibraryFolderAfterTheMetadataFolderOfMacOs() throws Exception {
		// the installation does not count the metadata folder as content: the library
		// folder is the next one
		assertOffered((name, version) -> ordered("__MACOSX/", "", //$NON-NLS-1$ //$NON-NLS-2$
				"__MACOSX/" + name + "-" + version + "/._" + LibraryManager.MANIFEST, "metadata", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				name + "-" + version + "/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void takesTheLibraryFolderAfterAFileInTheRoot() throws Exception {
		// the installation does not count a file in the root of the archive as content
		assertOffered((name, version) -> ordered("README.txt", "readme", //$NON-NLS-1$ //$NON-NLS-2$
				name + "-" + version + "/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void takesTheLibraryFolderAfterTheRootEntry() throws Exception {
		// "./" is the root itself, not content
		assertOffered((name, version) -> ordered("./", "", //$NON-NLS-1$ //$NON-NLS-2$
				"./" + name + "-" + version + "/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void takesTheEntryOfTheLibraryFolderAsFirstContent() throws Exception {
		// a directory entry of one segment is content: it is the library folder
		assertOffered((name, version) -> ordered(name + "-" + version + "/", "", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				name + "-" + version + "/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void keepsTheFirstContentFolderIfALaterFolderHasTheManifest() throws Exception {
		// the files before the first folder do not change the library folder: the
		// manifest of the second folder is not in it
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveManifestOutsideLibraryFolder,
				(name, version) -> ordered("README.txt", "readme", //$NON-NLS-1$ //$NON-NLS-2$
						name + "-" + version + "/typelib/a.txt", "a", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						"other/" + LibraryManager.MANIFEST, manifestText(name, version))); //$NON-NLS-1$
	}

	@Test
	void reportsAnEmptyArchive() throws Exception {
		// the end of central directory record is all of an archive without entries
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveWithoutManifest,
				name -> new ArchiveBytes(name, (_, _) -> {
					final byte[] archive = new byte[22];
					archive[0] = 'P';
					archive[1] = 'K';
					archive[2] = 5;
					archive[3] = 6;
					return archive;
				}));
	}

	@Test
	void reportsAStoredManifestWithAWrongChecksum() throws Exception {
		// one character of the content is changed, the manifest is still a valid
		// manifest of the library version
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] archive = zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
							manifestText(library, version), ZipEntry.STORED);
					final byte[] product = ("Product Name=\"" + library + "\"").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$ //$NON-NLS-2$
					int changed = -1;
					for (int i = 0; i + product.length <= archive.length && changed < 0; i++) {
						if (Arrays.equals(archive, i, i + product.length, product, 0, product.length)) {
							changed = i + product.length - 2;
						}
					}
					assertTrue(changed > 0);
					archive[changed] = 'X';
					return archive;
				}));
	}

	@Test
	void reportsAnArchiveBehindOtherData() throws Exception {
		// a valid archive after the stub of a self-extracting archive cannot be read
		// from its start, as the installation does: it is not offered
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] zip = zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
							manifestText(library, version), ZipEntry.DEFLATED);
					final byte[] stub = new byte[300];
					Arrays.fill(stub, (byte) 'M');
					final byte[] archive = Arrays.copyOf(stub, stub.length + zip.length);
					System.arraycopy(zip, 0, archive, stub.length, zip.length);
					return archive;
				}));
	}

	@Test
	void reportsAnArchiveWithMoreEntriesThanAreRead() throws Exception {
		// the manifest is the first entry: it is the number of entries that makes the
		// archive unusable
		assertArchiveProblem(
				name -> MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveTooLarge, name, TEST02,
						new Version(V1_1_0), String.valueOf(MAX_ENTRIES), String.valueOf(MAX_CONTENT_MIB)),
				name -> new ArchiveBytes(name, TEST02_ONLY,
						(library, version) -> zipWithEntries(library, version, MAX_ENTRIES + 1)));
	}

	@Test
	void reportsAnArchiveWithMoreContentThanIsRead() throws Exception {
		final byte[] archive = zipWithZeros(TEST02, new Version(V1_1_0), MAX_CONTENT_MIB * 1024 * 1024 + 1);
		assertArchiveProblem(
				name -> MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveTooLarge, name, TEST02,
						new Version(V1_1_0), String.valueOf(MAX_ENTRIES), String.valueOf(MAX_CONTENT_MIB)),
				name -> new ArchiveBytes(name, TEST02_ONLY, (_, _) -> archive));
	}

	@Test
	void stopsReadingAnEntryIfTheRefreshIsCancelled() throws Exception {
		setReadArchives(true);
		// 8192 buffers of the manifest copy and the entry after it, if the cancellation
		// is not checked for each
		final byte[] archive = zipWithZeros(TEST02, new Version(V1_1_0), 64L * 1024 * 1024);
		final ArchivesOnly source = new ArchiveBytes(unique(BROKEN_SOURCE), (_, _) -> archive);
		final AtomicInteger polls = new AtomicInteger();
		final NullProgressMonitor monitor = new NullProgressMonitor() {
			@Override
			public boolean isCanceled() {
				return polls.incrementAndGet() > 50;
			}
		};

		assertThrows(OperationCanceledException.class, () -> catalogue(source).refresh(monitor, true));

		assertTrue(polls.get() < 100, "the cancellation is checked for every buffer: " + polls.get()); //$NON-NLS-1$
	}

	@Test
	void tellsSourcesWithTheSameNameAndAnotherClassApart() throws Exception {
		setReadArchives(true);
		final String name = unique(SOURCE);
		final ArchiveBytes damaged = new ArchiveBytes(name, (_, _) -> new byte[] { 'P', 'K', 3, 4, 0 });
		final OnlineLibraryProvider first = catalogue(damaged);
		assertWarning(first.refresh(new NullProgressMonitor(), true),
				MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDamaged, name, TEST02, new Version(V1_1_0)));

		// another downloader of the same name does not share the problems of the first
		// one
		final ArchivesOnly valid = new ArchivesWith(name,
				(library, version) -> ordered(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(library, version)));
		final OnlineLibraryProvider second = catalogue(valid);
		final IStatus status = second.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(3, valid.archiveDownloads.get());
		assertTrue(second.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
	}

	@Test
	void tellsSourcesWithTheSameNameAndAnotherAddressApart() throws Exception {
		setReadArchives(true);
		final Version version = new Version(V1_1_0);
		final AtomicInteger damagedRequests = new AtomicInteger();
		final AtomicInteger validRequests = new AtomicInteger();
		final HttpServer damaged = serveArchive(zip(TEST02 + "-" + V1_1_0 + "/README.txt", "no manifest", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				ZipEntry.DEFLATED), damagedRequests);
		final HttpServer valid = serveArchive(zip(TEST02 + "-" + V1_1_0 + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
				manifestText(TEST02, version), ZipEntry.DEFLATED), validRequests);
		try {
			final StaticLayoutDownloader first = new StaticLayoutDownloader(address(damaged), _ -> {
				// no credentials
			});
			final StaticLayoutDownloader second = new StaticLayoutDownloader(address(valid), _ -> {
				// no credentials
			});
			assertEquals(first.getName(), second.getName());

			final OnlineLibraryProvider damagedCatalogue = new OnlineLibraryProvider(downloaders(first));
			final IStatus damagedStatus = damagedCatalogue.refresh(new NullProgressMonitor(), true);
			assertWarning(damagedStatus, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveWithoutManifest,
					first.getName(), TEST02, version));
			assertEquals(1, damagedRequests.get());

			// the other address has an archive of its own: the problem of the first one is
			// not its problem
			final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(downloaders(second));
			final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

			assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
			assertEquals(1, validRequests.get());
			assertTrue(catalogue.getLibrary(TEST02, version).isPresent());
		} finally {
			damaged.stop(0);
			valid.stop(0);
			deleteTree(LibraryTestFixtures.getDownloadFolder().resolve(TEST02 + "-" + V1_1_0)); //$NON-NLS-1$
		}
	}

	@Test
	void doesNotUseTheManifestReadFromTheArchiveOfAnotherSource() throws Exception {
		setReadArchives(true);
		final ArchivesOnly first = new ArchivesWith(unique(SOURCE),
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version, "<Required SymbolicName=\"test01\" Version=\"[1.0.0-2.0.0)\"/>"))); //$NON-NLS-1$
		assertTrue(catalogue(first).refresh(new NullProgressMonitor(), true).getSeverity() < IStatus.WARNING);
		assertCachedManifest();

		final ArchivesOnly second = new ArchivesWith(unique(OTHER_SOURCE),
				(name, version) -> ordered(name + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
						manifestText(name, version, "<Required SymbolicName=\"test01\" Version=\"[1.0.0-1.5.0)\"/>"))); //$NON-NLS-1$
		final OnlineLibraryProvider catalogue = catalogue(second);
		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(3, second.archiveDownloads.get(), "the manifest of the first source is not used"); //$NON-NLS-1$
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-1.5.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
		assertEquals(2, LibraryTestFixtures.getCachedManifests(TEST02, new Version(V1_1_0)).size(),
				"one manifest for each source"); //$NON-NLS-1$
	}

	@Test
	void remembersAtMostAThousandArchiveProblems() throws Exception {
		setReadArchives(true);
		final List<String> versions = new ArrayList<>();
		for (int patch = 0; patch <= 1000; patch++) {
			versions.add(new Version(1, 0, patch).toString());
		}
		final Path archive = archiveFolder.resolve("without-manifest.zip"); //$NON-NLS-1$
		Files.write(archive, zip("library/typelib/", "", ZipEntry.DEFLATED)); //$NON-NLS-1$ //$NON-NLS-2$
		final ArchivesOnly source = new ArchivesOnly(unique(BROKEN_SOURCE), Map.of(TEST02, versions)) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
				archiveDownloads.incrementAndGet();
				return new DownloadResult<>(archive);
			}
		};
		final OnlineLibraryProvider catalogue = catalogue(source);

		// more archives than the budget of one refresh
		refreshWithArchiveReads(catalogue, "2000"); //$NON-NLS-1$
		assertEquals(1001, source.archiveDownloads.get());
		refreshWithArchiveReads(catalogue, "2000"); //$NON-NLS-1$

		// the memory is bounded: the problem of the version that was remembered first
		// is forgotten
		assertTrue(source.archiveDownloads.get() > 1001, "an archive is downloaded again"); //$NON-NLS-1$
	}

	@Test
	void deletesAValidArchiveAfterItsManifestWasRead() throws Exception {
		// the archive was downloaded only to read its manifest, the installation
		// downloads it again
		setReadArchives(true);
		final ToTheDownloadFolder source = new ToTheDownloadFolder(unique(SOURCE), 0, (_, _) -> new byte[0]);
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
		assertCachedManifest();
		assertFalse(Files.exists(archive), "the archive is deleted once its manifest was read"); //$NON-NLS-1$
		assertNoPartialFiles();

		assertTrue(catalogue.refresh(new NullProgressMonitor(), true).getSeverity() < IStatus.WARNING);
		assertEquals(3, source.archiveDownloads.get(), "the manifests are served from the cache"); //$NON-NLS-1$
	}

	@Test
	void deletesAValidArchiveIfTheRefreshIsCancelled() throws Exception {
		setReadArchives(true);
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final ToTheDownloadFolder source = new ToTheDownloadFolder(unique(SOURCE), 0, (_, _) -> new byte[0]) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor m) throws OperationCanceledException {
				final DownloadResult<Path> result = super.downloadLibrary(symbolicName, range, preferredVersion, m);
				monitor.setCanceled(true);
				return result;
			}
		};
		final OnlineLibraryProvider catalogue = catalogue(source);

		assertThrows(OperationCanceledException.class, () -> catalogue.refresh(monitor, true));

		assertEquals(1, source.archiveDownloads.get(), "cancelled after the first download"); //$NON-NLS-1$
		try (Stream<Path> files = Files.list(downloadedArchives())) {
			assertEquals(List.of(), files.toList(), "the archive is deleted although the refresh is cancelled"); //$NON-NLS-1$
		}
		assertNoPartialFiles();
	}

	@Test
	void reportsAnArchiveDownloadWithoutFileAndOffersTheOtherVersions() throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
				if (TEST02.equals(symbolicName)) {
					// success without a file
					return new DownloadResult<>(null, DownloadResult.Status.OK, null);
				}
				return super.downloadLibrary(symbolicName, range, preferredVersion, monitor);
			}
		};
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, name, TEST02,
				new Version(V1_1_0), new DownloadResult<Path>(null, DownloadResult.Status.OK, null).message()));
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isEmpty(), "the version is not offered"); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST01, new Version(V1_0_0)).isPresent(), TEST01 + " " + V1_0_0); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST01, new Version(V1_1_0)).isPresent(), TEST01 + " " + V1_1_0); //$NON-NLS-1$
	}

	@Test
	void deletesAFileThatIsNoArchiveIfTheRefreshIsCancelled() throws Exception {
		setReadArchives(true);
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final ToTheDownloadFolder source = new ToTheDownloadFolder(unique(BROKEN_SOURCE), 3,
				(_, _) -> "<html>proxy</html>".getBytes(StandardCharsets.UTF_8)) { //$NON-NLS-1$
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor m) throws OperationCanceledException {
				final DownloadResult<Path> result = super.downloadLibrary(symbolicName, range, preferredVersion, m);
				monitor.setCanceled(true);
				return result;
			}
		};
		final OnlineLibraryProvider catalogue = catalogue(source);

		assertThrows(OperationCanceledException.class, () -> catalogue.refresh(monitor, true));

		assertEquals(1, source.archiveDownloads.get(), "cancelled after the first download"); //$NON-NLS-1$
		try (Stream<Path> files = Files.list(downloadedArchives())) {
			assertEquals(List.of(), files.toList(), "the file that is no archive is deleted"); //$NON-NLS-1$
		}
		assertNoCachedManifest();
		assertNoPartialFiles();
	}

	@Test
	void rejectsAManifestAboveTheMetadataLimit() throws Exception {
		setReadArchives(true);
		final String name = unique(LIMITED_SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = refreshWithMetadataLimit(catalogue, "16"); //$NON-NLS-1$

		final String tooLarge = MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				LibraryManager.MANIFEST, Long.valueOf(16),
				AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, name, TEST02,
				new Version(V1_1_0), tooLarge));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertNoCachedManifest();
		assertNoPartialFiles();
	}

	@Test
	void deletesAnArchiveWithAManifestAboveTheMetadataLimitInTheDownloadFolder() throws Exception {
		setReadArchives(true);
		final String name = unique(LIMITED_SOURCE);
		// no invalid download: the archives of the test data are copied to the download
		// folder
		final ToTheDownloadFolder source = new ToTheDownloadFolder(name, 0, (_, _) -> new byte[0]);
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = refreshWithMetadataLimit(catalogue, "16"); //$NON-NLS-1$

		final String tooLarge = MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				LibraryManager.MANIFEST, Long.valueOf(16),
				AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, name, TEST02,
				new Version(V1_1_0), tooLarge));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(archive), "the archive in the download folder is deleted"); //$NON-NLS-1$
		assertNoPartialFiles();
	}

	@Test
	void remembersAManifestAboveTheMetadataLimit() throws Exception {
		setReadArchives(true);
		final String name = unique(LIMITED_SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name);
		final OnlineLibraryProvider catalogue = catalogue(source);
		final String expected = tooLargeWarning(name);

		assertWarning(refreshWithMetadataLimit(catalogue, "16"), expected); //$NON-NLS-1$
		assertEquals(3, source.archiveDownloads.get());

		// the archives are not downloaded again, the problem is reported again
		assertWarning(refreshWithMetadataLimit(catalogue, "16"), expected); //$NON-NLS-1$
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
	}

	@Test
	void offersAVersionWithATooLargeArchiveManifestOnceTheSourceOffersItsManifest() throws Exception {
		setReadArchives(true);
		final String name = unique(LIMITED_SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name);
		final OnlineLibraryProvider catalogue = catalogue(source);
		assertWarning(refreshWithMetadataLimit(catalogue, "16"), tooLargeWarning(name)); //$NON-NLS-1$

		// the source offers the manifests now: each refresh asks for them first, the
		// versions are offered again without reading the archives
		source.offersManifests = true;
		final IStatus recovered = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(recovered.getSeverity() < IStatus.WARNING, recovered::toString);
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
	}

	@Test
	void readsAtMostTheArchiveBudgetOfASourceInOneRefresh() throws Exception {
		setReadArchives(true);
		final String name = unique(SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = refreshWithArchiveReads(catalogue, "2"); //$NON-NLS-1$

		// the third version is not offered yet, its archive is not downloaded
		assertEquals(2, source.archiveDownloads.get());
		assertWarning(status, notReadFromArchives(name, 1));
		assertEquals(2, offeredVersions(catalogue));
	}

	@Test
	void offersTheDeferredVersionsOnTheNextRefresh() throws Exception {
		setReadArchives(true);
		final String name = unique(SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name);
		final OnlineLibraryProvider catalogue = catalogue(source);
		refreshWithArchiveReads(catalogue, "2"); //$NON-NLS-1$

		// the manifests that were read are cached, the archive of the rest is read now
		final IStatus status = refreshWithArchiveReads(catalogue, "2"); //$NON-NLS-1$

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(3, offeredVersions(catalogue));
	}

	@Test
	void stopsReadingArchivesOnceTheirSizesReachTheArchiveLimit() throws Exception {
		setReadArchives(true);
		final String name = unique(SOURCE);
		final ArchivesOnly source = new ArchivesOnly(name);
		final OnlineLibraryProvider catalogue = catalogue(source);

		// every archive of the test data is larger than one byte
		final IStatus status = refreshWithLimit(catalogue, AbstractLibraryPackageDownloader.MAX_ARCHIVE_BYTES_PROPERTY,
				"1"); //$NON-NLS-1$

		assertEquals(1, source.archiveDownloads.get());
		assertWarning(status, notReadFromArchives(name, 2));
		assertEquals(1, offeredVersions(catalogue));
	}

	@Test
	void chargesTheBytesOfAFailedDownload() throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		// every download breaks off after 60 bytes, the limit is 100 bytes
		final ArchivesOnly source = new BrokenDownloads(name, 3, 60);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = refreshWithArchiveBytes(catalogue, "100"); //$NON-NLS-1$

		assertEquals(2, source.archiveDownloads.get());
		assertWarning(status, notReadFromArchives(name, 1));
		// a download that broke off is not remembered
		refreshWithArchiveBytes(catalogue, "100"); //$NON-NLS-1$
		assertEquals(4, source.archiveDownloads.get());
	}

	@Test
	void aFailedDownloadWithoutDataDoesNotEndTheReading() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new BrokenDownloads(unique(BROKEN_SOURCE), 2, 0);
		final OnlineLibraryProvider catalogue = catalogue(source);

		refreshWithArchiveBytes(catalogue, "100"); //$NON-NLS-1$

		// the version after the two failures is read
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(1, offeredVersions(catalogue));
	}

	@Test
	void readsTheVersionsAfterAnArchiveAboveTheLimitOnTheNextRefresh() throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		final ArchivesOnly source = new BrokenDownloads(name, 1, 101);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = refreshWithArchiveBytes(catalogue, "100"); //$NON-NLS-1$

		assertEquals(1, source.archiveDownloads.get());
		assertWarning(status, notReadFromArchives(name, 2));

		// the archive above the limit is remembered, the others are read with the
		// default limit
		catalogue.refresh(new NullProgressMonitor(), true);
		assertEquals(3, source.archiveDownloads.get());
		assertEquals(2, offeredVersions(catalogue));
	}

	@Test
	void aCancelledDownloadIsNotRemembered() throws Exception {
		setReadArchives(true);
		final AtomicBoolean cancel = new AtomicBoolean(true);
		final ArchivesOnly source = new BrokenDownloads(unique(BROKEN_SOURCE), 1, 101) {
			@Override
			public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
					final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
				final DownloadResult<Path> result = super.downloadLibrary(symbolicName, range, preferredVersion,
						monitor);
				if (cancel.getAndSet(false)) {
					throw new OperationCanceledException();
				}
				return result;
			}
		};
		final OnlineLibraryProvider catalogue = catalogue(source);
		assertThrows(OperationCanceledException.class, () -> refreshWithArchiveBytes(catalogue, "100")); //$NON-NLS-1$

		catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(4, source.archiveDownloads.get());
		assertEquals(3, offeredVersions(catalogue));
	}

	@Test
	void cataloguesSharingADownloaderCountTheirOwnDownloads() throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		// the three downloads of a refresh just reach the limit, the bytes of one more
		// download would keep the last one from being made
		final ArchivesOnly source = new BrokenDownloads(name, 3, 40);
		final OnlineLibraryProvider first = catalogue(source);
		final OnlineLibraryProvider second = catalogue(source);
		final String property = AbstractLibraryPackageDownloader.MAX_ARCHIVE_BYTES_PROPERTY;
		final String previousLimit = System.getProperty(property);
		System.setProperty(property, "100"); //$NON-NLS-1$
		try {
			final var concurrent = CompletableFuture.supplyAsync(() -> first.refresh(new NullProgressMonitor(), true));
			final IStatus status = second.refresh(new NullProgressMonitor(), true);

			assertFalse(warnings(status).contains(notReadFromArchives(name, 1)), status::toString);
			assertFalse(warnings(concurrent.get()).contains(notReadFromArchives(name, 1)));
			assertEquals(6, source.archiveDownloads.get());
		} finally {
			if (previousLimit == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previousLimit);
			}
		}
	}

	@Test
	void aRememberedArchiveProblemUsesNoBudget() throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		final ArchivesOnly source = new ArchivesWith(name,
				(library, version) -> ordered(library + "-" + version + "/typelib/", "")); //$NON-NLS-1$ //$NON-NLS-2$
		final OnlineLibraryProvider catalogue = catalogue(source);
		catalogue.refresh(new NullProgressMonitor(), true);
		assertEquals(3, source.archiveDownloads.get());

		final IStatus status = refreshWithArchiveReads(catalogue, "1"); //$NON-NLS-1$

		assertEquals(3, source.archiveDownloads.get());
		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveWithoutManifest, name, TEST02,
				new Version(V1_1_0)));
		assertTrue(warnings(status).stream().noneMatch(warning -> warning.equals(notReadFromArchives(name, 1))),
				status::toString);
	}

	@Test
	void theBudgetOfOneSourceDoesNotLimitAnother() throws Exception {
		setReadArchives(true);
		final String first = unique(SOURCE);
		final String second = unique(OTHER_SOURCE);
		final ArchivesOnly firstSource = new ArchivesOnly(first, Map.of(TEST01, List.of(V1_0_0, V1_1_0)));
		final ArchivesOnly secondSource = new ArchivesOnly(second, Map.of(TEST02, List.of(V1_1_0)));
		final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(new LibraryPackageDownloaderProvider(
				List.of(new MockDownloaderProvider(List.of(firstSource, secondSource)))));

		final IStatus status = refreshWithArchiveReads(catalogue, "1"); //$NON-NLS-1$

		assertEquals(1, firstSource.archiveDownloads.get());
		assertEquals(1, secondSource.archiveDownloads.get());
		assertWarning(status, notReadFromArchives(first, 1));
		assertTrue(warnings(status).stream().noneMatch(warning -> warning.startsWith(second)), status::toString);
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
	}

	private static String tooLargeWarning(final String source) {
		final String tooLarge = MessageFormat.format(Messages.OnlineLibraryProvider_ManifestTooLarge,
				LibraryManager.MANIFEST, Long.valueOf(16),
				AbstractLibraryPackageDownloader.MAX_METADATA_BYTES_PROPERTY);
		return MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, source, TEST02,
				new Version(V1_1_0), tooLarge);
	}

	@Test
	void readsTheManifestWithAMetadataLimitAboveTheIntegerRange() throws Exception {
		setReadArchives(true);
		final ArchivesOnly source = new ArchivesOnly(unique(LIMITED_SOURCE));

		// 8 GiB: a limit above Integer.MAX_VALUE must not wrap around
		final IStatus status = refreshWithMetadataLimit(catalogue(source), "8589934592"); //$NON-NLS-1$

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertCachedManifest();
	}

	@Test
	void aProjectCannotSwitchOnTheReadingOfArchives() throws Exception {
		assertProjectSetting(false, true, true, false);
	}

	@Test
	void aProjectReadsTheArchivesIfTheWorkspaceAndTheProjectSettingDo() throws Exception {
		assertProjectSetting(true, true, true, true);
	}

	@Test
	void theProjectSettingKeepsTheArchivesIfTheWorkspaceSettingReadsThem() throws Exception {
		assertProjectSetting(true, true, false, false);
	}

	/** the property page does not store a box that is not ticked */
	@Test
	void aProjectWithItsOwnSettingsKeepsTheArchivesIfItDoesNotStoreTheOption() throws Exception {
		assertProjectSetting(true, true, null, false);
	}

	@Test
	void theWorkspaceSettingAppliesIfTheProjectSettingsAreDisabled() throws Exception {
		assertProjectSetting(true, false, false, true);
	}

	@Test
	void aProjectCannotSwitchOnTheReadingOfArchivesOfACatalogueSharingItsSources() throws Exception {
		assertProjectSetting(false, true, true, false, true);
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
	void reportsAnArchiveWithoutCentralDirectory() throws Exception {
		// all entries are intact, the archive ends where the central directory starts
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] archive = archiveWithManifest(library, version);
					return Arrays.copyOf(archive, centralDirectory(archive));
				}));
	}

	@Test
	void reportsAnArchiveWithATruncatedCentralDirectory() throws Exception {
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] archive = archiveWithManifest(library, version);
					final ByteBuffer buffer = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
					final int size = buffer.getInt(archive.length - END_RECORD_BYTES + 12);
					return Arrays.copyOf(archive, centralDirectory(archive) + size / 2);
				}));
	}

	@Test
	void reportsAnArchiveWhoseCentralDirectoryCountsOtherEntries() throws Exception {
		// the entries of the archive can be read, but the end record counts two: the
		// installation does not open this archive
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] archive = archiveWithManifest(library, version);
					ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN)
							.putShort(archive.length - END_RECORD_BYTES + 10, (short) 2);
					return archive;
				}));
	}

	@Test
	void reportsAnArchiveWithDataAfterTheEndRecord() throws Exception {
		// stricter than the installation, which accepts such an archive
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> {
					final byte[] archive = archiveWithManifest(library, version);
					return Arrays.copyOf(archive, archive.length + 4);
				}));
	}

	@Test
	void readsTheManifestOfAnArchiveWithAComment() throws Exception {
		setReadArchives(true);
		// the comment looks like the start of an end of central directory record
		final byte[] comment = { 'P', 'K', 5, 6, 'c', 'o', 'm', 'm', 'e', 'n', 't' };
		final ArchivesOnly source = new ArchiveBytes(unique(SOURCE), (library, version) -> {
			final byte[] archive = archiveWithManifest(library, version);
			final byte[] commented = Arrays.copyOf(archive, archive.length + comment.length);
			ByteBuffer.wrap(commented).order(ByteOrder.LITTLE_ENDIAN).putShort(archive.length - END_RECORD_BYTES + 20,
					(short) comment.length);
			System.arraycopy(comment, 0, commented, archive.length, comment.length);
			return commented;
		});
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
		assertCachedManifest();
	}

	/** an archive without comment: its last 22 bytes are the end record */
	private static byte[] archiveWithManifest(final String library, final Version version) {
		final byte[] archive = zip(library + "-" + version + "/" + LibraryManager.MANIFEST, //$NON-NLS-1$ //$NON-NLS-2$
				manifestText(library, version), ZipEntry.STORED);
		assertEquals(0x06054b50,
				ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN).getInt(archive.length - END_RECORD_BYTES));
		return archive;
	}

	/** the offset of the central directory of an archive without comment */
	private static int centralDirectory(final byte[] archive) {
		final int offset = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN)
				.getInt(archive.length - END_RECORD_BYTES + 16);
		assertEquals(0x02014b50, ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN).getInt(offset));
		return offset;
	}

	@Test
	void reportsAManifestWithDamagedCompressedData() throws Exception {
		// the compressed manifest starts with a deflate block of the reserved type 11
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged, name -> new ArchiveBytes(name,
				(library, version) -> damageManifestData(library, version, new byte[] { 0x07 })));
	}

	@Test
	void reportsAManifestWithTruncatedCompressedData() throws Exception {
		// the compressed manifest is a final stored block of 65535 bytes, the entry
		// ends long before
		assertArchiveProblem(Messages.OnlineLibraryProvider_ArchiveDamaged,
				name -> new ArchiveBytes(name, (library, version) -> damageManifestData(library, version,
						new byte[] { 0x01, (byte) 0xFF, (byte) 0xFF, 0x00, 0x00 })));
	}

	@Test
	void reportsADamagedArchiveWithDataBeforeIt() throws Exception {
		// a self-extracting stub before the archive, whose central directory has a
		// broken signature: the file does not start like a ZIP archive, but ends with
		// the end of central directory record of one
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
		// e.g. a proxy or captive portal answers with an HTML page instead of the
		// archive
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
		assertNoCachedManifest();
		assertTrue(Files.exists(archiveFolder.resolve(TEST02 + "-" + V1_1_0 + ".zip")), //$NON-NLS-1$ //$NON-NLS-2$
				"a file outside the download folder is not deleted"); //$NON-NLS-1$

		// the archives are downloaded again and read
		final OnlineLibraryProvider retried = catalogue(source);
		final IStatus retry = retried.refresh(new NullProgressMonitor(), true);

		assertTrue(retry.getSeverity() < IStatus.WARNING, retry::toString);
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				retried.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
		assertEquals(6, source.archiveDownloads.get());
		assertCachedManifest();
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
		assertCachedManifest();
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
		final ToTheDownloadFolder source = new ToTheDownloadFolder(name, 3,
				(library, version) -> zip(library + "-" + version + "/README.txt", "no manifest", ZipEntry.DEFLATED)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final OnlineLibraryProvider catalogue = catalogue(source);
		final Path archive = downloadedArchive(TEST02, new Version(V1_1_0));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		final String expected = MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveWithoutManifest, name,
				TEST02, new Version(V1_1_0));
		assertWarning(status, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(archive), "the invalid archive in the download folder is deleted"); //$NON-NLS-1$
		assertNoCachedManifest();
		assertNoPartialFiles();

		// the damaged archive is remembered: not downloaded again, the problem is
		// reported again
		final IStatus again = catalogue.refresh(new NullProgressMonitor(), true);

		assertWarning(again, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());

		// the source offers the manifests now: each refresh asks for them first, the
		// versions are offered again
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

		assertWarning(status, MessageFormat.format(Messages.OnlineLibraryProvider_ArchiveDownloadFailed, SOURCE, TEST02,
				new Version(V1_1_0), Messages.OnlineLibraryProvider_NotAZipArchive));
		assertNoVersionOffered(catalogue);
		assertEquals(3, source.archiveDownloads.get());
		assertFalse(Files.exists(page), "the downloaded file in the download folder is deleted"); //$NON-NLS-1$
		assertNoPartialFiles();
	}

	/**
	 * Each version of the source has an archive with these entries: the version is
	 * offered.
	 */
	private void assertOffered(final BiFunction<String, Version, Map<String, String>> entries) throws Exception {
		setReadArchives(true);
		final OnlineLibraryProvider catalogue = catalogue(new ArchivesWith(unique(SOURCE), entries));

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertTrue(catalogue.getLibrary(TEST02, new Version(V1_1_0)).isPresent());
		assertCachedManifest();
	}

	private void assertArchiveProblem(final String pattern,
			final BiFunction<String, Version, Map<String, String>> entries) throws Exception {
		assertArchiveProblem(pattern, name -> new ArchivesWith(name, entries));
	}

	private void assertArchiveProblem(final String pattern, final Function<String, ArchivesOnly> sources)
			throws Exception {
		assertArchiveProblem(name -> MessageFormat.format(pattern, name, TEST02, new Version(V1_1_0)), sources);
	}

	/**
	 * Each version of the source has an archive with the same problem: it is
	 * reported, the version is not offered, and the archive is not downloaded again
	 * in this session.
	 *
	 * @param expectedWarning the warning for the name of the source
	 */
	private void assertArchiveProblem(final Function<String, String> expectedWarning,
			final Function<String, ArchivesOnly> sources) throws Exception {
		setReadArchives(true);
		final String name = unique(BROKEN_SOURCE);
		final ArchivesOnly source = sources.apply(name);
		final OnlineLibraryProvider catalogue = catalogue(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		final String expected = expectedWarning.apply(name);
		assertWarning(status, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(source.versionCount(), source.archiveDownloads.get());
		assertNoCachedManifest();
		assertTrue(Files.exists(archiveFolder.resolve(TEST02 + "-" + V1_1_0 + ".zip")), //$NON-NLS-1$ //$NON-NLS-2$
				"an archive outside the download folder is not deleted"); //$NON-NLS-1$
		assertNoPartialFiles();

		// the archive is not downloaded again in this session, the problem is reported
		// again
		final IStatus again = catalogue.refresh(new NullProgressMonitor(), true);
		assertWarning(again, expected);
		assertNoVersionOffered(catalogue);
		assertEquals(source.versionCount(), source.archiveDownloads.get());
	}

	/** the entries of an archive in this order: names and contents alternate */
	private static Map<String, String> ordered(final String... namesAndContents) {
		final Map<String, String> entries = new LinkedHashMap<>();
		for (int i = 0; i < namesAndContents.length; i += 2) {
			entries.put(namesAndContents[i], namesAndContents[i + 1]);
		}
		return entries;
	}

	/**
	 * an archive of the library folder with the manifest, first, and the given
	 * number of entries in all
	 */
	private static byte[] zipWithEntries(final String library, final Version version, final int entries) {
		final String folder = library + "-" + version + "/"; //$NON-NLS-1$ //$NON-NLS-2$
		final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			zip.putNextEntry(new ZipEntry(folder + LibraryManager.MANIFEST));
			zip.write(manifestText(library, version).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			for (int i = 1; i < entries; i++) {
				zip.putNextEntry(new ZipEntry(folder + "typelib/f" + i)); //$NON-NLS-1$
				zip.closeEntry();
			}
		} catch (final IOException e) {
			throw new UncheckedIOException(e);
		}
		return bytes.toByteArray();
	}

	/**
	 * An archive of the library folder with its manifest, first, and an entry of
	 * the given number of zero bytes, which are compressed very well.
	 */
	private static byte[] zipWithZeros(final String library, final Version version, final long zeros) {
		final String folder = library + "-" + version + "/"; //$NON-NLS-1$ //$NON-NLS-2$
		final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			zip.putNextEntry(new ZipEntry(folder + LibraryManager.MANIFEST));
			zip.write(manifestText(library, version).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.putNextEntry(new ZipEntry(folder + "typelib/zeros.bin")); //$NON-NLS-1$
			final byte[] chunk = new byte[1024 * 1024];
			for (long written = 0; written < zeros; written += chunk.length) {
				zip.write(chunk, 0, (int) Math.min(chunk.length, zeros - written));
			}
			zip.closeEntry();
		} catch (final IOException e) {
			throw new UncheckedIOException(e);
		}
		return bytes.toByteArray();
	}

	/**
	 * Serves a static library layout of test02 1.1.0 without a manifest, with the
	 * given archive, at the loopback address.
	 */
	private static HttpServer serveArchive(final byte[] archive, final AtomicInteger archiveRequests)
			throws IOException {
		final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); //$NON-NLS-1$
		server.createContext("/", exchange -> { //$NON-NLS-1$
			final String path = exchange.getRequestURI().getPath();
			final byte[] body;
			final int status;
			if ("/libraries/index.json".equals(path)) { //$NON-NLS-1$
				status = 200;
				body = "{\"formatVersion\": 1, \"libraries\": {\"test02\": [\"1.1.0\"]}}" //$NON-NLS-1$
						.getBytes(StandardCharsets.UTF_8);
			} else if (("/libraries/test02/1.1.0/test02-1.1.0.zip").equals(path)) { //$NON-NLS-1$
				archiveRequests.incrementAndGet();
				status = 200;
				body = archive;
			} else {
				status = 404;
				body = new byte[0];
			}
			exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
			if (body.length > 0) {
				exchange.getResponseBody().write(body);
			}
			exchange.close();
		});
		server.start();
		return server;
	}

	private static String address(final HttpServer server) {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/libraries/"; //$NON-NLS-1$ //$NON-NLS-2$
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
		return manifestText(library, version, ""); //$NON-NLS-1$
	}

	/** a manifest with the given {@code Required} elements as dependencies */
	private static String manifestText(final String library, final Version version, final String required) {
		final String dependencies = required.isEmpty() ? "" : "<Dependencies>" + required + "</Dependencies>"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		return "<Manifest>" + dependencies + "<Product Name=\"" + library + "\" SymbolicName=\"" + library //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				+ "\"><VersionInfo Version=\"" + version + "\"/></Product></Manifest>"; //$NON-NLS-1$ //$NON-NLS-2$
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
	 * An archive with two entries of the same name, the manifest of the library
	 * folder: the ZIP format allows it, the stream writer does not, so the name of
	 * the second entry is changed afterwards.
	 */
	private static byte[] zipWithTwoManifestsInTheLibraryFolder(final String library, final Version version) {
		final String folder = library + "-" + version + "/"; //$NON-NLS-1$ //$NON-NLS-2$
		final String manifest = manifestText(library, version);
		final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (final String name : List.of(LibraryManager.MANIFEST, "MANIFEST.MG")) { //$NON-NLS-1$
				zip.putNextEntry(new ZipEntry(folder + name));
				zip.write(manifest.getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
		} catch (final IOException e) {
			throw new UncheckedIOException(e);
		}
		final byte[] archive = bytes.toByteArray();
		final byte[] changed = (folder + "MANIFEST.MG").getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
		final byte[] duplicate = (folder + LibraryManager.MANIFEST).getBytes(StandardCharsets.UTF_8);
		// the name is in the local header and in the central directory of the entry
		int replaced = 0;
		for (int i = 0; i + changed.length <= archive.length; i++) {
			if (Arrays.equals(archive, i, i + changed.length, changed, 0, changed.length)) {
				System.arraycopy(duplicate, 0, archive, i, duplicate.length);
				replaced++;
			}
		}
		assertEquals(2, replaced);
		return archive;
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
		// the local header of the only entry is at 0: 30 bytes, then the name and the
		// extra field
		final ByteBuffer header = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(0x04034b50, header.getInt(0));
		final int data = 30 + Short.toUnsignedInt(header.getShort(26)) + Short.toUnsignedInt(header.getShort(28));
		System.arraycopy(start, 0, archive, data, start.length);
		return archive;
	}

	private static String notReadFromArchives(final String source, final int versions) {
		return MessageFormat.format(Messages.OnlineLibraryProvider_ArchivesNotRead, source, Integer.valueOf(versions));
	}

	private static long offeredVersions(final OnlineLibraryProvider catalogue) {
		return Stream.of(new Version(V1_0_0), new Version(V1_1_0))
				.flatMap(version -> Stream.of(TEST01, TEST02).map(library -> catalogue.getLibrary(library, version)))
				.filter(Optional::isPresent).count();
	}

	private static IStatus refreshWithArchiveReads(final OnlineLibraryProvider catalogue, final String reads) {
		return refreshWithLimit(catalogue, AbstractLibraryPackageDownloader.MAX_ARCHIVE_READS_PER_REFRESH_PROPERTY,
				reads);
	}

	private static IStatus refreshWithArchiveBytes(final OnlineLibraryProvider catalogue, final String bytes) {
		return refreshWithLimit(catalogue, AbstractLibraryPackageDownloader.MAX_ARCHIVE_BYTES_PROPERTY, bytes);
	}

	private static IStatus refreshWithLimit(final OnlineLibraryProvider catalogue, final String property,
			final String limit) {
		final String previousLimit = System.getProperty(property);
		System.setProperty(property, limit);
		try {
			return catalogue.refresh(new NullProgressMonitor(), true);
		} finally {
			if (previousLimit == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previousLimit);
			}
		}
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
		final Path folder = LibraryTestFixtures.getDownloadFolder().resolve(TEST02 + "-" + V1_1_0); //$NON-NLS-1$
		if (Files.isDirectory(folder)) {
			try (Stream<Path> files = Files.list(folder)) {
				assertEquals(List.of(), files.filter(file -> file.getFileName().toString().endsWith(".part")).toList()); //$NON-NLS-1$
			}
		}
	}

	private static void assertProjectSetting(final boolean workspaceValue, final boolean projectSettingsActive,
			final Boolean projectValue, final boolean readsArchives) throws Exception {
		assertProjectSetting(workspaceValue, projectSettingsActive, projectValue, readsArchives, false);
	}

	/**
	 * @param projectValue  the value stored in the project, or {@code null} if none
	 *                      is stored
	 * @param sharedSources whether the catalogue reuses the sources of another
	 *                      catalogue, as Manage Libraries does when it is opened
	 *                      from the manifest editor
	 */
	private static void assertProjectSetting(final boolean workspaceValue, final boolean projectSettingsActive,
			final Boolean projectValue, final boolean readsArchives, final boolean sharedSources) throws Exception {
		setReadArchives(workspaceValue);
		// a project of its own, no project of the workspace is touched
		final IProject testProject = ResourcesPlugin.getWorkspace().getRoot().getProject(PROJECT + System.nanoTime());
		testProject.create(null);
		try {
			testProject.open(null);
			final org.osgi.service.prefs.Preferences node = new ProjectScope(testProject)
					.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
			node.putBoolean(PreferenceProvider.PROJECT_STORE_ACTIVE, projectSettingsActive);
			if (projectValue != null) {
				node.putBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST,
						projectValue.booleanValue());
			}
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

	private static OnlineLibraryProvider catalogue(final ILibraryPackageDownloader endpoint) {
		return new OnlineLibraryProvider(downloaders(endpoint));
	}

	private static LibraryPackageDownloaderProvider downloaders(final ILibraryPackageDownloader endpoint) {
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

	/** the manifest of test02 1.1.0 is kept in the cache of a source */
	private static void assertCachedManifest() throws IOException {
		assertEquals(1, LibraryTestFixtures.getCachedManifests(TEST02, new Version(V1_1_0)).size(),
				"the manifest is kept in the cache of the source"); //$NON-NLS-1$
	}

	private static void assertNoCachedManifest() throws IOException {
		assertEquals(List.of(), LibraryTestFixtures.getCachedManifests(TEST02, new Version(V1_1_0)),
				"the manifest is not cached"); //$NON-NLS-1$
	}

	/**
	 * Removes the manifests this test caches and their folders if nothing else is
	 * in them: another test expects that no download folder of test02 exists.
	 */
	private static void deleteCachedManifests() throws IOException {
		for (final String[] version : new String[][] { { TEST01, V1_0_0 }, { TEST01, V1_1_0 }, { TEST02, V1_1_0 } }) {
			LibraryTestFixtures.deleteCachedManifests(version[0], new Version(version[1]));
		}
	}

	/**
	 * Offers archives of the test data, but no manifests next to them, unless
	 * {@link #offersManifests} is set.
	 */
	private static class ArchivesOnly extends MockEndpoint {
		final AtomicInteger archiveDownloads = new AtomicInteger();
		volatile boolean offersManifests;
		private final int versionCount;

		ArchivesOnly() {
			this(SOURCE);
		}

		ArchivesOnly(final String name) {
			this(name, Map.of(TEST01, List.of(V1_0_0, V1_1_0), TEST02, List.of(V1_1_0)));
		}

		ArchivesOnly(final String name, final Map<String, List<String>> libraries) {
			super(name, libraries);
			versionCount = libraries.values().stream().mapToInt(List::size).sum();
		}

		/** the number of versions of all libraries, each of them has an archive */
		int versionCount() {
			return versionCount;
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

	/** The first downloads fail after the given number of bytes. */
	private static class BrokenDownloads extends ArchivesOnly {
		private final int failures;
		private final long bytes;

		BrokenDownloads(final String name, final int failures, final long bytes) {
			super(name);
			this.failures = failures;
			this.bytes = bytes;
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
			// repeated refreshes go on failing if all versions fail
			if (failures == versionCount() || archiveDownloads.get() < failures) {
				archiveDownloads.incrementAndGet();
				ReceivedBytes.of(this).addAndGet(bytes);
				return new DownloadResult<>(DownloadResult.Status.ERROR, "broken download"); //$NON-NLS-1$
			}
			return super.downloadLibrary(symbolicName, range, preferredVersion, monitor);
		}
	}

	/**
	 * Downloads the archives to the download folder, as a library source does: the
	 * first downloads give the given bytes, the next ones the archives of the test
	 * data.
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

		ArchivesWith(final String name, final Map<String, List<String>> libraries,
				final BiFunction<String, Version, Map<String, String>> entries) {
			super(name, libraries);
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

		ArchiveBytes(final String name, final Map<String, List<String>> libraries,
				final BiFunction<String, Version, byte[]> content) {
			super(name, libraries);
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
