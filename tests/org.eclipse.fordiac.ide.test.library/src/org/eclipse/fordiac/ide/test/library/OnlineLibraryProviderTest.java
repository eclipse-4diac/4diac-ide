/*******************************************************************************
 * Copyright (c) 2026 Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *   Andrii Kozhushko - versions without a valid manifest are not offered
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.stream.Stream;

import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

/**
 * Reads the dependencies of the online library catalogue from the manifests of
 * an injected endpoint, and reuses the library sources of another catalogue.
 */
class OnlineLibraryProviderTest {
	private static final long TIMEOUT_SECONDS = 10;
	private static final String ENDPOINT = "Endpoint"; //$NON-NLS-1$
	private static final String TEST01 = "test01"; //$NON-NLS-1$
	private static final String TEST02 = "test02"; //$NON-NLS-1$
	private static final Version V1_0_0 = new Version(1, 0, 0);
	private static final Version V1_1_0 = new Version(1, 1, 0);
	// test02 1.1.0 requires test01 [1.0.0-2.0.0), here the closing bracket is missing
	private static final String VALID_RANGE = "[1.0.0-2.0.0)"; //$NON-NLS-1$
	private static final String INVALID_RANGE = "[1.0.0-2.0.0"; //$NON-NLS-1$
	private static final String FAILURE = "HTTP 500"; //$NON-NLS-1$
	private static final String NO_MANIFEST = "this is no manifest"; //$NON-NLS-1$

	private final MockDownloaderProvider source = new MockDownloaderProvider(List.of());
	private final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(
			new LibraryPackageDownloaderProvider(List.of(source)));

	@AfterAll
	static void cleanupAfterClass() throws IOException {
		MockDownloader.cleanUp();
	}

	@Test
	void skipsVersionWhoseManifestHasAnInvalidDependencyRange() throws IOException {
		final Path fixture = new MockDownloader().downloadManifest(TEST02, V1_1_0, null).result();
		final Path invalid = Files.createTempFile("fordiac-invalid-range", ".MF"); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			Files.writeString(invalid, Files.readString(fixture).replace(VALID_RANGE, INVALID_RANGE));
			source.configure(new MockEndpoint(ENDPOINT) {
				@Override
				public DownloadResult<Path> downloadManifest(final String symbolicName, final Version version,
						final IProgressMonitor monitor) {
					if (TEST02.equals(symbolicName) && V1_1_0.equals(version)) {
						return new DownloadResult<>(invalid);
					}
					return super.downloadManifest(symbolicName, version, monitor);
				}
			});

			final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

			assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
			assertTrue(Stream.of(status.getChildren()).map(IStatus::getMessage)
					.anyMatch(message -> message.startsWith(ENDPOINT) && message.contains(TEST02 + " " + V1_1_0) //$NON-NLS-1$
							&& message.contains(INVALID_RANGE)),
					status::toString);
			assertTrue(catalogue.getLibrary(TEST02, V1_1_0).isEmpty(), "the version with the invalid manifest"); //$NON-NLS-1$
			assertTrue(catalogue.getLibrary(TEST02, V1_0_0).isPresent(), "other versions of the library"); //$NON-NLS-1$
			assertTrue(catalogue.getLibrary(TEST01, V1_0_0).isPresent(), "other libraries"); //$NON-NLS-1$
		} finally {
			Files.delete(invalid);
		}
	}

	@Test
	void skipsVersionWhoseManifestDownloadFails() throws IOException {
		assertManifestFailureSkipsVersion(new DownloadResult<>(DownloadResult.Status.ERROR, FAILURE),
				MessageFormat.format(Messages.OnlineLibraryProvider_ManifestDownloadFailed, ENDPOINT, TEST02, V1_1_0,
						FAILURE));
	}

	@Test
	void skipsVersionWhoseManifestSourceIsMisconfigured() throws IOException {
		assertManifestFailureSkipsVersion(new DownloadResult<>(DownloadResult.Status.CONFIG_ERROR, FAILURE),
				MessageFormat.format(Messages.OnlineLibraryProvider_ManifestDownloadFailed, ENDPOINT, TEST02, V1_1_0,
						FAILURE));
	}

	@Test
	void skipsVersionWhoseManifestCannotBeRead() throws IOException {
		final Path fixture = new MockDownloader().downloadManifest(TEST02, V1_1_0, null).result();
		final Path truncated = Files.createTempFile("fordiac-truncated", ".MF"); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			final String text = Files.readString(fixture);
			Files.writeString(truncated, text.substring(0, text.length() / 2));
			assertManifestFailureSkipsVersion(new DownloadResult<>(truncated), MessageFormat
					.format(Messages.OnlineLibraryProvider_ManifestUnreadable, ENDPOINT, TEST02, V1_1_0));
			assertTrue(Files.exists(truncated), "a file outside the download folder is not deleted"); //$NON-NLS-1$
		} finally {
			Files.deleteIfExists(truncated);
		}
	}

	@Test
	void skipsVersionWhoseManifestIsNotFound() throws IOException {
		// the archives are not read by default
		deleteCachedManifest(TEST02, V1_1_0);
		final CountingEndpoint endpoint = new CountingEndpoint(
				_ -> new DownloadResult<>(DownloadResult.Status.NOT_FOUND, FAILURE));
		source.configure(endpoint);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(1, endpoint.requests.get(), "the manifest of test02 1.1.0 is requested"); //$NON-NLS-1$
		assertEquals(0, endpoint.archiveDownloads.get(), "no archive is downloaded"); //$NON-NLS-1$
		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		assertEquals(List.of(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestsNotFound, ENDPOINT,
				Integer.valueOf(1))), warnings(status), status::toString);
		assertOnlyTheVersionIsSkipped();
	}

	@Test
	void offersTheVersionAgainOnceItsManifestCanBeDownloaded() throws IOException {
		assertOfferedAgain(new DownloadResult<>(DownloadResult.Status.ERROR, FAILURE));
	}

	@Test
	void offersTheVersionAgainOnceItsManifestIsFound() throws IOException {
		assertOfferedAgain(new DownloadResult<>(DownloadResult.Status.NOT_FOUND, FAILURE));
	}

	@Test
	void offersTheVersionAgainOnceItsManifestCanBeRead() throws IOException {
		final Path unreadable = Files.createTempFile("fordiac-unreadable", ".MF"); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			Files.writeString(unreadable, NO_MANIFEST);
			assertOfferedAgain(new DownloadResult<>(unreadable));
		} finally {
			Files.deleteIfExists(unreadable);
		}
	}

	@Test
	void deletesAnUnreadableManifestInTheDownloadFolder() throws IOException {
		final Path downloaded = cachedManifestPath(TEST02, V1_1_0);
		deleteCachedManifest(TEST02, V1_1_0);
		// as a library source does, the manifest is downloaded to the download folder
		final CountingEndpoint endpoint = new CountingEndpoint(_ -> {
			try {
				Files.createDirectories(downloaded.getParent());
				Files.writeString(downloaded, NO_MANIFEST);
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			return new DownloadResult<>(downloaded);
		});
		source.configure(endpoint);
		try {
			final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

			assertEquals(1, endpoint.requests.get(), "the manifest of test02 1.1.0 is requested"); //$NON-NLS-1$
			assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
			assertEquals(List.of(MessageFormat.format(Messages.OnlineLibraryProvider_ManifestUnreadable, ENDPOINT,
					TEST02, V1_1_0)), warnings(status), status::toString);
			assertFalse(Files.exists(downloaded), "the unreadable manifest is deleted"); //$NON-NLS-1$
			assertOnlyTheVersionIsSkipped();
		} finally {
			deleteCachedManifest(TEST02, V1_1_0);
		}
	}

	@Test
	void downloadsAnUnreadableCachedManifestAgain() throws IOException {
		final Path cached = cachedManifestPath(TEST02, V1_1_0);
		Files.createDirectories(cached.getParent());
		Files.writeString(cached, NO_MANIFEST);
		final AtomicBoolean deletedBeforeDownload = new AtomicBoolean();
		// as a library source does, the manifest is downloaded to the download folder
		final CountingEndpoint endpoint = new CountingEndpoint(_ -> {
			deletedBeforeDownload.set(!Files.exists(cached));
			try {
				Files.copy(new MockDownloader().downloadManifest(TEST02, V1_1_0, null).result(), cached,
						StandardCopyOption.REPLACE_EXISTING);
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			return new DownloadResult<>(cached);
		});
		source.configure(endpoint);
		try {
			final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

			assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
			assertEquals(1, endpoint.requests.get(), "the manifest is downloaded again in the same refresh"); //$NON-NLS-1$
			assertTrue(deletedBeforeDownload.get(), "the unreadable cached manifest is deleted"); //$NON-NLS-1$
			assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange(VALID_RANGE)),
					catalogue.getLibrary(TEST02, V1_1_0).orElseThrow().dependencies());
			assertTrue(catalogue.getLibrary(TEST02, V1_0_0).isPresent(), "other versions of the library"); //$NON-NLS-1$
		} finally {
			deleteCachedManifest(TEST02, V1_1_0);
		}
	}

	@Test
	void offersTheVersionAgainOnceItsDependencyRangeIsCorrected() throws IOException {
		final Path cached = cachedManifestPath(TEST02, V1_1_0);
		final String valid = Files.readString(new MockDownloader().downloadManifest(TEST02, V1_1_0, null).result());
		// as a library source does, the manifest is downloaded to the download folder
		final CountingEndpoint endpoint = new CountingEndpoint(request -> {
			try {
				Files.createDirectories(cached.getParent());
				Files.writeString(cached, request == 0 ? valid.replace(VALID_RANGE, INVALID_RANGE) : valid);
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			return new DownloadResult<>(cached);
		});
		source.configure(endpoint);
		try {
			deleteCachedManifest(TEST02, V1_1_0);
			final IStatus first = catalogue.refresh(new NullProgressMonitor(), true);

			assertEquals(IStatus.WARNING, first.getSeverity(), first::toString);
			assertTrue(catalogue.getLibrary(TEST02, V1_1_0).isEmpty(), "the version with the invalid range"); //$NON-NLS-1$
			assertTrue(Files.notExists(cached), "the manifest with the invalid range is not kept"); //$NON-NLS-1$

			final IStatus second = catalogue.refresh(new NullProgressMonitor(), true);

			assertTrue(second.getSeverity() < IStatus.WARNING, second::toString);
			assertEquals(2, endpoint.requests.get(), "the corrected manifest is downloaded"); //$NON-NLS-1$
			assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange(VALID_RANGE)),
					catalogue.getLibrary(TEST02, V1_1_0).orElseThrow().dependencies());
		} finally {
			deleteCachedManifest(TEST02, V1_1_0);
		}
	}

	@SuppressWarnings("static-method")
	@Test
	void reusesTheSourcesOfAnotherCatalogue() {
		final AtomicInteger lookups = new AtomicInteger();
		final OnlineLibraryProvider editor = new OnlineLibraryProvider(
				countingSources(lookups, new MockEndpoint(ENDPOINT)));
		editor.refresh(new NullProgressMonitor(), false);

		final OnlineLibraryProvider wizard = new OnlineLibraryProvider(editor);
		final IStatus status = wizard.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(1, lookups.get(), "the downloaders of the other catalogue are reused"); //$NON-NLS-1$
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange(VALID_RANGE)),
				wizard.getLibrary(TEST02, V1_1_0).orElseThrow().dependencies());
	}

	@SuppressWarnings("static-method")
	@Test
	void looksUpTheSourcesIfTheOtherCatalogueWasNotRefreshed() {
		final AtomicInteger lookups = new AtomicInteger();
		final OnlineLibraryProvider editor = new OnlineLibraryProvider(
				countingSources(lookups, new MockEndpoint(ENDPOINT)));

		final OnlineLibraryProvider wizard = new OnlineLibraryProvider(editor);
		final IStatus status = wizard.refresh(new NullProgressMonitor(), false);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(1, lookups.get(), "the sources are looked up as the other catalogue would"); //$NON-NLS-1$
		assertTrue(wizard.getLibrary(TEST02, V1_1_0).isPresent(), status::toString);
	}

	@SuppressWarnings("static-method")
	@Test
	void waitsForARunningRefreshOfTheOtherCatalogue() throws Exception {
		final CountDownLatch catalogueRequested = new CountDownLatch(1);
		final CountDownLatch releaseCatalogue = new CountDownLatch(1);
		final AtomicInteger catalogueRequests = new AtomicInteger();
		final AtomicInteger lookups = new AtomicInteger();
		final MockEndpoint slowEndpoint = new MockEndpoint(ENDPOINT) {
			@Override
			public DownloadResult<Map<String, List<String>>> availableLibrariesAndVersions(
					final IProgressMonitor monitor) {
				catalogueRequests.incrementAndGet();
				catalogueRequested.countDown();
				try {
					releaseCatalogue.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				return super.availableLibrariesAndVersions(monitor);
			}
		};
		final OnlineLibraryProvider editor = new OnlineLibraryProvider(countingSources(lookups, slowEndpoint));
		final OnlineLibraryProvider wizard = new OnlineLibraryProvider(editor);
		final AtomicReference<Thread> wizardThread = new AtomicReference<>();
		final ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			final Future<IStatus> editorRefresh = executor
					.submit(() -> editor.refresh(new NullProgressMonitor(), false));
			assertTrue(catalogueRequested.await(TIMEOUT_SECONDS, TimeUnit.SECONDS),
					"the editor loads its catalogue"); //$NON-NLS-1$
			final Future<IStatus> wizardRefresh = executor.submit(() -> {
				wizardThread.set(Thread.currentThread());
				return wizard.refresh(new NullProgressMonitor(), true);
			});

			awaitBlocked(wizardThread);
			assertEquals(1, catalogueRequests.get(), "only the editor has requested the catalogue"); //$NON-NLS-1$

			releaseCatalogue.countDown();
			final IStatus editorStatus = editorRefresh.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			final IStatus wizardStatus = wizardRefresh.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			assertTrue(editorStatus.getSeverity() < IStatus.WARNING, editorStatus::toString);
			assertTrue(wizardStatus.getSeverity() < IStatus.WARNING, wizardStatus::toString);
			assertEquals(1, lookups.get(), "the wizard reuses the downloaders of the editor"); //$NON-NLS-1$
			assertTrue(wizard.getLibrary(TEST02, V1_1_0).isPresent(), wizardStatus::toString);
		} finally {
			releaseCatalogue.countDown();
			executor.shutdownNow();
		}
	}

	@SuppressWarnings("static-method")
	@Test
	void doesNotLoadTheCatalogueOfASharedDownloaderConcurrently() throws Exception {
		final AtomicBoolean slow = new AtomicBoolean();
		final CountDownLatch catalogueRequested = new CountDownLatch(1);
		final CountDownLatch releaseCatalogue = new CountDownLatch(1);
		final AtomicInteger loading = new AtomicInteger();
		final AtomicInteger maxLoading = new AtomicInteger();
		final MockEndpoint sharedEndpoint = new MockEndpoint(ENDPOINT) {
			@Override
			public DownloadResult<Map<String, List<String>>> availableLibrariesAndVersions(
					final IProgressMonitor monitor) {
				maxLoading.accumulateAndGet(loading.incrementAndGet(), Math::max);
				try {
					if (slow.get()) {
						catalogueRequested.countDown();
						releaseCatalogue.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
					}
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
				} finally {
					loading.decrementAndGet();
				}
				return super.availableLibrariesAndVersions(monitor);
			}
		};
		final OnlineLibraryProvider editor = new OnlineLibraryProvider(
				countingSources(new AtomicInteger(), sharedEndpoint));
		editor.refresh(new NullProgressMonitor(), false);
		slow.set(true);
		final OnlineLibraryProvider firstWizard = new OnlineLibraryProvider(editor);
		final OnlineLibraryProvider secondWizard = new OnlineLibraryProvider(editor);
		final AtomicReference<Thread> secondThread = new AtomicReference<>();
		final ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			final Future<IStatus> firstRefresh = executor
					.submit(() -> firstWizard.refresh(new NullProgressMonitor(), true));
			assertTrue(catalogueRequested.await(TIMEOUT_SECONDS, TimeUnit.SECONDS),
					"the first wizard loads the catalogue"); //$NON-NLS-1$
			final Future<IStatus> secondRefresh = executor.submit(() -> {
				secondThread.set(Thread.currentThread());
				return secondWizard.refresh(new NullProgressMonitor(), true);
			});

			awaitBlocked(secondThread);
			releaseCatalogue.countDown();
			final IStatus firstStatus = firstRefresh.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			final IStatus secondStatus = secondRefresh.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			assertTrue(firstStatus.getSeverity() < IStatus.WARNING, firstStatus::toString);
			assertTrue(secondStatus.getSeverity() < IStatus.WARNING, secondStatus::toString);
			assertEquals(1, maxLoading.get(),
					"the wizards load the catalogue of the shared downloader one at a time"); //$NON-NLS-1$
			assertTrue(secondWizard.getLibrary(TEST02, V1_1_0).isPresent(), secondStatus::toString);
		} finally {
			releaseCatalogue.countDown();
			executor.shutdownNow();
		}
	}

	/**
	 * The manifest of test02 1.1.0 gives {@code result}: the warning names the
	 * version, which is not offered, while its other versions and the other
	 * libraries are.
	 */
	private void assertManifestFailureSkipsVersion(final DownloadResult<Path> result, final String expected)
			throws IOException {
		deleteCachedManifest(TEST02, V1_1_0);
		final CountingEndpoint endpoint = new CountingEndpoint(_ -> result);
		source.configure(endpoint);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(1, endpoint.requests.get(), "the manifest of test02 1.1.0 is requested"); //$NON-NLS-1$
		assertEquals(0, endpoint.archiveDownloads.get(), "no archive is downloaded"); //$NON-NLS-1$
		assertEquals(IStatus.WARNING, status.getSeverity(), status::toString);
		assertEquals(List.of(expected), warnings(status), status::toString);
		assertOnlyTheVersionIsSkipped();
	}

	/**
	 * The manifest of test02 1.1.0 gives {@code firstResult} on the first
	 * refresh, the fixture manifest on the next one: the version is offered again
	 * with its dependencies.
	 */
	private void assertOfferedAgain(final DownloadResult<Path> firstResult) throws IOException {
		deleteCachedManifest(TEST02, V1_1_0);
		final CountingEndpoint endpoint = new CountingEndpoint(request -> request == 0 ? firstResult : null);
		source.configure(endpoint);

		final IStatus first = catalogue.refresh(new NullProgressMonitor(), true);

		assertEquals(IStatus.WARNING, first.getSeverity(), first::toString);
		assertOnlyTheVersionIsSkipped();

		final IStatus second = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(second.getSeverity() < IStatus.WARNING, second::toString);
		assertEquals(2, endpoint.requests.get(), "the manifest is requested again"); //$NON-NLS-1$
		assertEquals(0, endpoint.archiveDownloads.get(), "no archive is downloaded"); //$NON-NLS-1$
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange(VALID_RANGE)),
				catalogue.getLibrary(TEST02, V1_1_0).orElseThrow().dependencies());
		assertTrue(catalogue.getLibrary(TEST02, V1_0_0).isPresent(), "other versions of the library"); //$NON-NLS-1$
	}

	/** test02 1.1.0 is not offered, its other versions and the other libraries are */
	private void assertOnlyTheVersionIsSkipped() {
		assertTrue(catalogue.getLibrary(TEST02, V1_1_0).isEmpty(), "the version without a valid manifest"); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST02, V1_0_0).isPresent(), "other versions of the library"); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST01, V1_0_0).isPresent(), "other libraries"); //$NON-NLS-1$
		assertTrue(catalogue.getLibrary(TEST01, V1_1_0).isPresent(), "other libraries"); //$NON-NLS-1$
	}

	private static List<String> warnings(final IStatus status) {
		return Stream.of(status.getChildren()).filter(child -> child.getSeverity() == IStatus.WARNING)
				.map(IStatus::getMessage).toList();
	}

	/**
	 * Serves the fixtures, but gives the manifest of test02 1.1.0 by the index of
	 * the request ({@code null} for the fixture manifest), and counts the requests
	 * of that manifest and all archive downloads.
	 */
	private static final class CountingEndpoint extends MockEndpoint {
		private final IntFunction<DownloadResult<Path>> manifests;
		private final AtomicInteger requests = new AtomicInteger();
		private final AtomicInteger archiveDownloads = new AtomicInteger();

		CountingEndpoint(final IntFunction<DownloadResult<Path>> manifests) {
			super(ENDPOINT);
			this.manifests = manifests;
		}

		@Override
		public DownloadResult<Path> downloadManifest(final String symbolicName, final Version version,
				final IProgressMonitor monitor) {
			if (TEST02.equals(symbolicName) && V1_1_0.equals(version)) {
				final DownloadResult<Path> result = manifests.apply(requests.getAndIncrement());
				if (result != null) {
					return result;
				}
			}
			return super.downloadManifest(symbolicName, version, monitor);
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) {
			archiveDownloads.incrementAndGet();
			return super.downloadLibrary(symbolicName, range, preferredVersion, monitor);
		}
	}

	/**
	 * A manifest in the download folder is used instead of downloading it. Its
	 * folder is deleted as well if nothing else is in it: another test expects
	 * that no download folder of test02 exists.
	 */
	private static void deleteCachedManifest(final String symbolicName, final Version version) throws IOException {
		final Path manifest = cachedManifestPath(symbolicName, version);
		Files.deleteIfExists(manifest);
		try (Stream<Path> content = Files.isDirectory(manifest.getParent()) ? Files.list(manifest.getParent())
				: Stream.empty()) {
			if (content.findAny().isEmpty()) {
				Files.deleteIfExists(manifest.getParent());
			}
		}
	}

	private static Path cachedManifestPath(final String symbolicName, final Version version) {
		return ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toPath()
				.resolve(LibraryManager.PACKAGE_DOWNLOAD_DIRECTORY).resolve(symbolicName + "-" + version) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
	}

	private static LibraryPackageDownloaderProvider countingSources(final AtomicInteger lookups,
			final MockEndpoint endpoint) {
		return new LibraryPackageDownloaderProvider(List.of(() -> {
			lookups.incrementAndGet();
			return List.<ILibraryPackageDownloader>of(endpoint);
		}));
	}

	/** Waits until the thread blocks, e.g. on the lock of another catalogue. */
	private static void awaitBlocked(final AtomicReference<Thread> thread) throws InterruptedException {
		final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
		while (thread.get() == null || thread.get().getState() != Thread.State.BLOCKED) {
			assertTrue(System.nanoTime() < deadline,
					"the refresh does not wait for the other catalogue"); //$NON-NLS-1$
			Thread.sleep(10);
		}
	}
}
