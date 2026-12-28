/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.fordiac.ide.library.internal.ArchiveLocks;
import org.eclipse.fordiac.ide.library.internal.PrivateDownload;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Checks how an archive is taken from the download folder under the lock of its
 * library name, so that the installation can use it without the lock.
 */
@SuppressWarnings("static-method")
class PrivateDownloadTest {

	private static final String NAME = "org.eclipse.fordiac.test.privatedownload"; //$NON-NLS-1$

	private static final String ARCHIVE = "org.eclipse.fordiac.test.privatedownload-1.0.0.zip"; //$NON-NLS-1$

	private static final String CACHED_MANIFEST = "MANIFEST-0123456789abcdef.MF"; //$NON-NLS-1$

	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private Path downloadFolder;

	@BeforeEach
	void createDownloadFolder() throws IOException {
		downloadFolder = Files.createTempDirectory("private-download-test"); //$NON-NLS-1$
	}

	@AfterEach
	void deleteDownloadFolder() throws IOException {
		try (Stream<Path> files = Files.walk(downloadFolder)) {
			files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
		}
	}

	@Test
	void aPrivateDownloadHoldsTheArchiveLockOnlyWhileDownloading() {
		assertTimeoutPreemptively(TIMEOUT, () -> {
			final CountDownLatch downloading = new CountDownLatch(1);
			final CountDownLatch finish = new CountDownLatch(1);
			final AtomicReference<PrivateDownload> taken = new AtomicReference<>();
			final Thread installer = new Thread(() -> {
				try {
					taken.set(PrivateDownload.take(NAME, null, () -> {
						downloading.countDown();
						await(finish);
						return archive();
					}));
				} catch (final IOException e) {
					throw new AssertionError(e);
				}
			});
			installer.start();
			downloading.await();

			// the lock is held as long as the archive is downloaded
			final AtomicBoolean acquired = new AtomicBoolean();
			final Thread other = new Thread(() -> {
				try (ArchiveLocks.Held held = ArchiveLocks.lock(NAME, null)) {
					acquired.set(true);
				}
			});
			other.start();
			awaitWaiting(other);
			assertFalse(acquired.get());

			finish.countDown();
			installer.join();
			other.join();
			assertTrue(acquired.get());

			// the archive is still in use, the lock is free
			assertNotNull(taken.get());
			assertTrue(Files.isRegularFile(taken.get().file()));
			ArchiveLocks.lock(NAME, null).close();
			taken.get().close();
		});
	}

	@Test
	void aPrivateDownloadLeavesTheSharedFolderAndItsManifestCache() throws IOException {
		final Path shared = archive();
		final Path cache = Files.writeString(downloadFolder.resolve(CACHED_MANIFEST), "Bundle-SymbolicName: x\n"); //$NON-NLS-1$

		try (PrivateDownload download = PrivateDownload.take(NAME, null, () -> shared)) {
			assertFalse(Files.exists(shared), "the shared file is moved away"); //$NON-NLS-1$
			assertEquals("archive", Files.readString(download.file(), StandardCharsets.UTF_8)); //$NON-NLS-1$
			assertEquals(ARCHIVE, download.file().getFileName().toString());
			assertTrue(Files.isRegularFile(cache), "the cached manifest stays"); //$NON-NLS-1$
		}
		assertTrue(Files.isRegularFile(cache), "the cached manifest stays"); //$NON-NLS-1$
	}

	@Test
	void closingAPrivateDownloadDeletesItsFolder() throws IOException {
		final PrivateDownload download = PrivateDownload.take(NAME, null, () -> archive());
		final Path folder = download.file().getParent();
		assertEquals(downloadFolder, folder.getParent());

		download.close();

		assertFalse(Files.exists(download.file()));
		assertFalse(Files.exists(folder));
		assertEquals(List.of(), listing());
	}

	@Test
	void aDownloadWithoutFileGivesNoPrivateDownloadAndReleasesTheLock() throws IOException {
		assertNull(PrivateDownload.take(NAME, null, () -> null));

		assertTimeoutPreemptively(TIMEOUT, () -> ArchiveLocks.lock(NAME, null).close());
	}

	@Test
	void aFailedDownloadReleasesTheLock() {
		final IOException failure = assertThrows(IOException.class, () -> PrivateDownload.take(NAME, null, () -> {
			throw new IOException("download failed"); //$NON-NLS-1$
		}));

		assertEquals("download failed", failure.getMessage()); //$NON-NLS-1$
		assertTimeoutPreemptively(TIMEOUT, () -> ArchiveLocks.lock(NAME, null).close());
	}

	@Test
	void aCancelledWaitDoesNotDownload() {
		assertTimeoutPreemptively(TIMEOUT, () -> {
			final NullProgressMonitor monitor = new NullProgressMonitor();
			final AtomicBoolean downloaded = new AtomicBoolean();
			final AtomicReference<Throwable> result = new AtomicReference<>();
			try (ArchiveLocks.Held holder = ArchiveLocks.lock(NAME, null)) {
				final Thread installer = new Thread(() -> {
					try {
						PrivateDownload.take(NAME, monitor, () -> {
							downloaded.set(true);
							return archive();
						});
					} catch (final OperationCanceledException | IOException e) {
						result.set(e);
					}
				});
				installer.start();
				awaitWaiting(installer);
				monitor.setCanceled(true);
				installer.join();
			}

			assertTrue(result.get() instanceof OperationCanceledException, String.valueOf(result.get()));
			assertFalse(downloaded.get());
		});
	}

	/** The file a library source downloads an archive to. */
	private Path archive() throws IOException {
		return Files.writeString(downloadFolder.resolve(ARCHIVE), "archive", StandardCharsets.UTF_8); //$NON-NLS-1$
	}

	private List<String> listing() throws IOException {
		try (Stream<Path> files = Files.list(downloadFolder)) {
			return files.map(file -> file.getFileName().toString()).toList();
		}
	}

	private static void await(final CountDownLatch latch) throws IOException {
		try {
			latch.await();
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException(e);
		}
	}

	private static void awaitWaiting(final Thread thread) throws InterruptedException {
		while (thread.getState() != Thread.State.TIMED_WAITING) {
			Thread.sleep(1);
		}
	}
}
