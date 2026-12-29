/*******************************************************************************
 * Copyright (c) 2026 Dev
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Dev - initial implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.crypto.spec.PBEKeySpec;

import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.eclipse.equinox.security.storage.provider.IProviderHints;
import org.eclipse.fordiac.ide.library.download.HttpLibraryDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySource;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySourceStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("nls")
class HttpLibrarySourceStoreTest {

	private static final Map<String, ?> OPTIONS = Map.of(IProviderHints.DEFAULT_PASSWORD,
			new PBEKeySpec("fixture-only-password".toCharArray()), IProviderHints.PROMPT_USER, Boolean.FALSE);
	private static final HttpLibrarySource PRIVATE = new HttpLibrarySource("Engineering",
			"https://example.test/engineering/", true, "engineer", "private-password");
	private static final HttpLibrarySource PUBLIC = new HttpLibrarySource("Public", "http://example.test/public/",
			false, "", "");

	@TempDir
	Path directory;

	@Test
	void privateConfigurationIsEncryptedAndWorkspaceIsolated() throws Exception {
		final Path first = directory.resolve("first");
		final Path second = directory.resolve("second");
		final var firstStore = new HttpLibrarySourceStore(first, OPTIONS);
		firstStore.save(List.of(PRIVATE, PUBLIC));
		final byte[] original = Files.readAllBytes(first);
		new HttpLibrarySourceStore(second, OPTIONS)
				.save(List.of(new HttpLibrarySource(PRIVATE.name(), PRIVATE.url(), true, "service", "other-password")));
		assertArrayEquals(original, Files.readAllBytes(first));
		assertEquals(List.of(PRIVATE, PUBLIC), reopened(first).load());
		final String serialized = Files.readString(first);
		assertFalse(serialized.contains(PRIVATE.password()));
		assertFalse(serialized.contains(PRIVATE.username()));
		assertFalse(PRIVATE.toString().contains(PRIVATE.password()));
		assertEquals(PRIVATE.name(), PRIVATE.toString());
	}

	@Test
	void removingPrivateSourceRemovesItsStoredCredentials() throws Exception {
		final Path file = directory.resolve("removed");
		final var store = new HttpLibrarySourceStore(file, OPTIONS);
		store.save(List.of(PRIVATE));
		store.save(List.of(PUBLIC));
		assertEquals(List.of(PUBLIC), reopened(file).load());
		final Path copy = directory.resolve("inspection");
		Files.copy(file, copy);
		final var secure = SecurePreferencesFactory.open(copy.toUri().toURL(), OPTIONS);
		assertFalse(secure.isEncrypted("sources"));
		assertFalse(secure.get("sources", "").contains(PRIVATE.password()));
	}

	@Test
	void publicSourcesDoNotRequireAPassword() throws Exception {
		final var store = new HttpLibrarySourceStore(directory.resolve("public"),
				Map.of(IProviderHints.PROMPT_USER, Boolean.FALSE));
		store.save(List.of(PUBLIC));
		assertEquals(List.of(PUBLIC), store.load());
	}

	@Test
	void privateSourcesAreNeverSavedWithoutEncryption() throws Exception {
		final Path file = directory.resolve("no-password");
		final var store = new HttpLibrarySourceStore(file, Map.of(IProviderHints.PROMPT_USER, Boolean.FALSE));
		store.save(List.of(PUBLIC));
		final byte[] saved = Files.readAllBytes(file);
		assertThrows(IOException.class, () -> store.save(List.of(PRIVATE)));
		assertArrayEquals(saved, Files.readAllBytes(file));
		assertEquals(List.of(PUBLIC), store.load());
	}

	@Test
	void failedWriteKeepsTheSavedConfigurationAndAllowsRetry() throws Exception {
		final Path file = directory.resolve("failure");
		final var store = new HttpLibrarySourceStore(file, OPTIONS);
		store.save(List.of(PRIVATE));
		final byte[] saved = Files.readAllBytes(file);
		final Path pending = file.resolveSibling(file.getFileName() + ".pending");
		Files.delete(pending);
		Files.createDirectory(pending);
		Files.writeString(pending.resolve("blocker"), "fixture");
		assertThrows(IOException.class, () -> store.save(List.of(PUBLIC)));
		assertArrayEquals(saved, Files.readAllBytes(file));
		assertEquals(List.of(PRIVATE), store.load());
		Files.delete(pending.resolve("blocker"));
		Files.delete(pending);
		Files.copy(file, pending, StandardCopyOption.COPY_ATTRIBUTES);
		store.save(List.of(PUBLIC));
		assertEquals(List.of(PUBLIC), reopened(file).load());
	}

	@ParameterizedTest
	@ValueSource(strings = { "workspace with spaces", "workspace#one", "workspace%20one", "workspace-\u00fc" })
	void supportsWorkspacePathCharacters(final String name) throws Exception {
		final Path file = directory.resolve(name).resolve("sources");
		new HttpLibrarySourceStore(file, OPTIONS).save(List.of(PRIVATE));
		assertEquals(List.of(PRIVATE), reopened(file).load());
	}

	@Test
	void duplicateNamesCannotReplaceSavedConfiguration() throws Exception {
		final Path file = directory.resolve("duplicates");
		final var store = new HttpLibrarySourceStore(file, OPTIONS);
		store.save(List.of(PUBLIC));
		final long revision = HttpLibrarySourceStore.revision();
		assertThrows(IllegalArgumentException.class, () -> store.save(List.of(PRIVATE, PRIVATE)));
		assertEquals(revision, HttpLibrarySourceStore.revision());
		assertEquals(List.of(PUBLIC), reopened(file).load());
	}

	@ParameterizedTest
	@ValueSource(strings = { "file:/tmp/", "https://user:password@example.test/", "https://example.test/?key=secret",
			"https://example.test/#fragment", "not a URL" })
	void rejectsInvalidSourceAddresses(final String url) {
		assertThrows(IllegalArgumentException.class, () -> new HttpLibrarySource("Source", url, false, "", ""));
	}

	@Test
	void validatesBasicCredentialsAndClearsCredentialsForPublicSources() {
		assertThrows(IllegalArgumentException.class,
				() -> new HttpLibrarySource("Source", PUBLIC.url(), true, "user", "password"));
		assertThrows(IllegalArgumentException.class,
				() -> new HttpLibrarySource("Source", PRIVATE.url(), true, "user:name", "password"));
		assertThrows(IllegalArgumentException.class,
				() -> new HttpLibrarySource("Source", PRIVATE.url(), true, "user", "pass\nword"));
		final var publicSource = new HttpLibrarySource("Source", PUBLIC.url(), false, "old-user", "old-password");
		assertEquals("", publicSource.username());
		assertEquals("", publicSource.password());
	}

	@Test
	void registryDiscoversFreshConfigurationAndSharedActivation() throws Exception {
		final var store = HttpLibrarySourceStore.getDefault();
		final var previous = store.load();
		try {
			store.save(List.of(PUBLIC));
			final var provider = new LibraryPackageDownloaderProvider();
			final var first = provider.getActiveDownloaders();
			assertTrue(first.status().isOK(), first.status()::toString);
			final var downloader = first.downloaders().stream().filter(HttpLibraryDownloader.class::isInstance)
					.findFirst().orElseThrow();
			downloader.setActive(false);
			try {
				assertFalse(provider.getActiveDownloaders().downloaders().stream()
						.anyMatch(HttpLibraryDownloader.class::isInstance));
			} finally {
				downloader.setActive(true);
			}
			store.save(List.of(new HttpLibrarySource("Replacement", PUBLIC.url(), false, "", "")));
			assertEquals(List.of("Replacement"), provider.getActiveDownloaders().downloaders().stream()
					.filter(HttpLibraryDownloader.class::isInstance).map(source -> source.getName()).toList());
		} finally {
			store.save(previous);
		}
	}

	private HttpLibrarySourceStore reopened(final Path file) throws IOException {
		final Path copy = directory.resolve(UUID.randomUUID().toString());
		Files.copy(file, copy);
		return new HttpLibrarySourceStore(copy, OPTIONS);
	}
}
