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
package org.eclipse.fordiac.ide.gitlab.preferences;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.spec.PBEKeySpec;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.eclipse.equinox.security.storage.StorageException;
import org.eclipse.equinox.security.storage.provider.IProviderHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.osgi.service.prefs.BackingStoreException;

class GitLabEndpointsStoreTest {

	private static final Map<String, ?> STORAGE_OPTIONS = Map.of(IProviderHints.DEFAULT_PASSWORD,
			new PBEKeySpec("test password".toCharArray()), IProviderHints.PROMPT_USER, Boolean.FALSE); //$NON-NLS-1$
	private static final GitLabEndpoint ORIGINAL = endpoint("Server", "original-token"); //$NON-NLS-1$ //$NON-NLS-2$

	@TempDir
	Path directory;

	private final List<IEclipsePreferences> preferences = new ArrayList<>();

	@Test
	void workspaceStorageUrlRetainsUncServer() throws Exception {
		assumeTrue(java.io.File.separatorChar == '\\');
		final Path file = Path.of("\\\\server\\share\\workspace\\gitlab-endpoints"); //$NON-NLS-1$
		assertEquals("//server/share/workspace/gitlab-endpoints", //$NON-NLS-1$
				WorkspaceGitLabEndpoints.toStorageURL(file).getPath());
	}

	@AfterEach
	void removePreferences() throws BackingStoreException {
		for (final IEclipsePreferences prefs : preferences) {
			final var parent = prefs.parent();
			prefs.removeNode();
			parent.flush();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "Other", "Server" })
	void savingAnotherWorkspacePreservesCredentials(final String name) throws Exception {
		final WorkspaceGitLabEndpoints first = workspace("first"); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints second = workspace("second"); //$NON-NLS-1$
		first.save(List.of(ORIGINAL));
		final byte[] saved = Files.readAllBytes(file("first")); //$NON-NLS-1$
		final GitLabEndpoint other = endpoint(name, "other-token"); //$NON-NLS-1$
		second.save(List.of(other));
		assertEquals(List.of(ORIGINAL), first.load());
		assertEquals(List.of(other), second.load());
		assertArrayEquals(saved, Files.readAllBytes(file("first"))); //$NON-NLS-1$
		assertEquals(List.of(ORIGINAL), reopened("first").load()); //$NON-NLS-1$
	}

	@Test
	void renameChangeAndRemoveOnlyAffectTheirWorkspace() throws Exception {
		final WorkspaceGitLabEndpoints first = workspace("first"); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints second = workspace("second"); //$NON-NLS-1$
		first.save(List.of(ORIGINAL));
		second.save(List.of(ORIGINAL));
		final GitLabEndpoint renamed = new GitLabEndpoint("Renamed", "https://other.example", "new-token"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		second.save(List.of(renamed));
		assertEquals(List.of(renamed), second.load());
		assertEquals(List.of(ORIGINAL), first.load());
		second.save(List.of());
		assertEquals(List.of(), second.load());
		assertEquals(List.of(), reopened("second").load()); //$NON-NLS-1$
		assertEquals(List.of(ORIGINAL), reopened("first").load()); //$NON-NLS-1$
	}

	@Test
	void concurrentWorkspacesKeepIndependentSnapshots() throws Exception {
		final WorkspaceGitLabEndpoints first = workspace("first"); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints second = workspace("second"); //$NON-NLS-1$
		try (var executor = Executors.newFixedThreadPool(2)) {
			final var firstSave = executor.submit(() -> {
				for (int i = 0; i < 10; i++) {
					first.save(List.of(endpoint("Server", "first-" + i))); //$NON-NLS-1$ //$NON-NLS-2$
				}
				return null;
			});
			final var secondSave = executor.submit(() -> {
				for (int i = 0; i < 10; i++) {
					second.save(List.of(endpoint("Server", "second-" + i))); //$NON-NLS-1$ //$NON-NLS-2$
				}
				return null;
			});
			firstSave.get();
			secondSave.get();
		}
		assertEquals(List.of(endpoint("Server", "first-9")), reopened("first").load()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertEquals(List.of(endpoint("Server", "second-9")), reopened("second").load()); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void migratesSharedCredentialsWithoutChangingTheSharedKeyring() throws Exception {
		final ISecurePreferences shared = secure(directory.resolve("shared")); //$NON-NLS-1$
		shared.node("Server").put("token", ORIGINAL.token(), true); //$NON-NLS-1$ //$NON-NLS-2$
		shared.node("Unused").put("token", "another-workspace", true); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		shared.flush();
		final byte[] originalKeyring = Files.readAllBytes(directory.resolve("shared")); //$NON-NLS-1$
		final IEclipsePreferences firstPrefs = preferences(ORIGINAL);
		final IEclipsePreferences secondPrefs = preferences(ORIGINAL);
		final WorkspaceGitLabEndpoints first = workspace("first"); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints second = workspace("second"); //$NON-NLS-1$
		assertEquals(List.of(ORIGINAL), GitLabEndpointsStore.loadEndpoints(firstPrefs, first, () -> shared));
		first.save(List.of(endpoint("Server", "replacement"))); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(ORIGINAL), GitLabEndpointsStore.loadEndpoints(secondPrefs, second, () -> shared));
		second.save(List.of());
		assertEquals(ORIGINAL.token(), shared.node("Server").get("token", null)); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals("another-workspace", shared.node("Unused").get("token", null)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertArrayEquals(originalKeyring, Files.readAllBytes(directory.resolve("shared"))); //$NON-NLS-1$
		assertEquals(List.of(), GitLabEndpointsStore.loadEndpoints(secondPrefs, second, () -> {
			throw new AssertionError("An initialized workspace must not reopen the shared keyring"); //$NON-NLS-1$
		}));
	}

	@Test
	void migratesOldPlaintextTokenOnlyAfterSavingEncryptedConfiguration() throws Exception {
		final IEclipsePreferences prefs = preferences();
		prefs.put(PreferenceConstants.P_GITLAB_URL, ORIGINAL.url());
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, ORIGINAL.token());
		final WorkspaceGitLabEndpoints storage = workspace("legacy"); //$NON-NLS-1$
		final GitLabEndpoint migrated = new GitLabEndpoint("Legacy", ORIGINAL.url(), ORIGINAL.token()); //$NON-NLS-1$
		assertEquals(List.of(migrated), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		assertNull(prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
		assertNull(prefs.get(PreferenceConstants.P_GITLAB_URL, null));
		assertEquals(List.of(migrated), reopened("legacy").load()); //$NON-NLS-1$
		assertFalse(Files.readString(file("legacy")).contains(ORIGINAL.token())); //$NON-NLS-1$
	}

	@Test
	void doesNotDiscardLegacyTokenWithoutAUrl() throws Exception {
		final IEclipsePreferences prefs = preferences();
		prefs.put(PreferenceConstants.P_GITLAB_URL, ""); //$NON-NLS-1$
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, ORIGINAL.token());
		assertEquals(List.of(), GitLabEndpointsStore.loadEndpoints(prefs, workspace("orphan"), () -> null)); //$NON-NLS-1$
		assertEquals(ORIGINAL.token(), prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
	}

	@Test
	void migratesLegacyTokenAfterUrlIsRestored() throws Exception {
		final IEclipsePreferences prefs = preferences();
		prefs.put(PreferenceConstants.P_GITLAB_URL, ""); //$NON-NLS-1$
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, ORIGINAL.token());
		final WorkspaceGitLabEndpoints storage = workspace("restored"); //$NON-NLS-1$
		assertEquals(List.of(), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		prefs.put(PreferenceConstants.P_GITLAB_URL, ORIGINAL.url());
		final GitLabEndpoint migrated = new GitLabEndpoint("Legacy", ORIGINAL.url(), ORIGINAL.token()); //$NON-NLS-1$
		assertEquals(List.of(migrated), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		assertEquals(List.of(migrated), reopened("restored").load()); //$NON-NLS-1$
		assertNull(prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
	}

	@Test
	void restoredLegacyTokenDoesNotReplaceNewWorkspaceCredentials() throws Exception {
		final IEclipsePreferences prefs = preferences();
		prefs.put(PreferenceConstants.P_GITLAB_URL, ""); //$NON-NLS-1$
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, ORIGINAL.token());
		final WorkspaceGitLabEndpoints storage = workspace("restored-existing"); //$NON-NLS-1$
		assertEquals(List.of(), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		final GitLabEndpoint current = endpoint("Current", "new-token"); //$NON-NLS-1$ //$NON-NLS-2$
		storage.save(List.of(current));
		prefs.put(PreferenceConstants.P_GITLAB_URL, ORIGINAL.url());
		final GitLabEndpoint migrated = new GitLabEndpoint("Legacy", ORIGINAL.url(), ORIGINAL.token()); //$NON-NLS-1$
		assertEquals(List.of(current, migrated), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		assertEquals(List.of(current, migrated), reopened("restored-existing").load()); //$NON-NLS-1$
	}

	@ParameterizedTest
	@ValueSource(strings = { "put", "flush" })
	void failedRestoredLegacyMigrationCanBeRetried(final String operation) throws Exception {
		final IEclipsePreferences prefs = preferences();
		prefs.put(PreferenceConstants.P_GITLAB_URL, ""); //$NON-NLS-1$
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, ORIGINAL.token());
		final Path file = file("restored-failure"); //$NON-NLS-1$
		final Path pending = pending(file);
		final AtomicBoolean fail = new AtomicBoolean();
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending,
				failing(secure(pending), operation, fail));
		assertEquals(List.of(), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		prefs.put(PreferenceConstants.P_GITLAB_URL, ORIGINAL.url());
		fail.set(true);
		final Class<? extends Exception> failure = operation.equals("flush") ? IOException.class //$NON-NLS-1$
				: StorageException.class;
		assertThrows(failure, () -> GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		assertEquals(ORIGINAL.token(), prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
		assertEquals(ORIGINAL.url(), prefs.get(PreferenceConstants.P_GITLAB_URL, null));
		assertEquals(List.of(), reopened("restored-failure").load()); //$NON-NLS-1$
		fail.set(false);
		final GitLabEndpoint migrated = new GitLabEndpoint("Legacy", ORIGINAL.url(), ORIGINAL.token()); //$NON-NLS-1$
		assertEquals(List.of(migrated), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		assertNull(prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
	}

	@Test
	void reportsLegacyPreferenceFlushFailureWithoutLosingCredentials() throws Exception {
		final IEclipsePreferences prefs = preferences();
		prefs.put(PreferenceConstants.P_GITLAB_URL, ORIGINAL.url());
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, ORIGINAL.token());
		final IEclipsePreferences broken = (IEclipsePreferences) Proxy.newProxyInstance(
				IEclipsePreferences.class.getClassLoader(), new Class<?>[] { IEclipsePreferences.class },
				(proxy, method, args) -> {
					if (method.getName().equals("flush")) { //$NON-NLS-1$
						throw new BackingStoreException("Injected preference failure"); //$NON-NLS-1$
					}
					try {
						return method.invoke(prefs, args);
					} catch (final InvocationTargetException e) {
						throw e.getCause();
					}
				});
		final WorkspaceGitLabEndpoints storage = workspace("legacy-flush"); //$NON-NLS-1$
		assertThrows(BackingStoreException.class,
				() -> GitLabEndpointsStore.loadEndpoints(broken, storage, () -> null));
		assertEquals(ORIGINAL.token(), prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
		final GitLabEndpoint migrated = new GitLabEndpoint("Legacy", ORIGINAL.url(), ORIGINAL.token()); //$NON-NLS-1$
		assertEquals(List.of(migrated), reopened("legacy-flush").load()); //$NON-NLS-1$
		assertEquals(List.of(migrated), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		assertNull(prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null));
	}

	@Test
	void legacyNameConflictDoesNotOverwriteAnEndpoint() throws Exception {
		final GitLabEndpoint existing = endpoint("Legacy", "existing-token"); //$NON-NLS-1$ //$NON-NLS-2$
		final IEclipsePreferences prefs = preferences(existing);
		prefs.put(PreferenceConstants.P_GITLAB_URL, "https://legacy.example"); //$NON-NLS-1$
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, "legacy-token"); //$NON-NLS-1$
		final ISecurePreferences shared = secure(directory.resolve("shared")); //$NON-NLS-1$
		shared.node("Legacy").put("token", existing.token(), true); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(existing, new GitLabEndpoint("Legacy1", "https://legacy.example", "legacy-token")), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				GitLabEndpointsStore.loadEndpoints(prefs, workspace("legacy"), () -> shared)); //$NON-NLS-1$
	}

	@Test
	void migratesUrlWithoutTokenAndDoesNotResurrectRemovedCredentials() throws Exception {
		final IEclipsePreferences prefs = preferences(ORIGINAL);
		final WorkspaceGitLabEndpoints storage = workspace("empty-token"); //$NON-NLS-1$
		final GitLabEndpoint withoutToken = new GitLabEndpoint(ORIGINAL.name(), ORIGINAL.url(), ""); //$NON-NLS-1$
		assertEquals(List.of(withoutToken), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
		storage.save(List.of());
		assertEquals(List.of(), GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> null));
	}

	@ParameterizedTest
	@ValueSource(strings = { "put", "flush" })
	void failedSavePreservesSavedCredentialsAndCanBeRetried(final String operation) throws Exception {
		final Path file = file("failure"); //$NON-NLS-1$
		final Path pending = pending(file);
		final AtomicBoolean fail = new AtomicBoolean();
		final ISecurePreferences secure = failing(secure(pending), operation, fail);
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending, secure);
		storage.save(List.of(ORIGINAL));
		final byte[] saved = Files.readAllBytes(file);
		fail.set(true);
		final Class<? extends Exception> failure = operation.equals("flush") ? IOException.class //$NON-NLS-1$
				: StorageException.class;
		assertThrows(failure, () -> storage.save(List.of(endpoint("Replacement", "new-token")))); //$NON-NLS-1$ //$NON-NLS-2$
		assertArrayEquals(saved, Files.readAllBytes(file));
		assertEquals(List.of(ORIGINAL), storage.load());
		assertEquals(List.of(ORIGINAL), reopened("failure").load()); //$NON-NLS-1$
		fail.set(false);
		final GitLabEndpoint replacement = endpoint("Replacement", "new-token"); //$NON-NLS-1$ //$NON-NLS-2$
		storage.save(List.of(replacement));
		assertEquals(List.of(replacement), storage.load());
	}

	@Test
	void failedPublicationPreservesTheSavedFile() throws Exception {
		final Path file = file("failure"); //$NON-NLS-1$
		final Path pending = pending(file);
		final ISecurePreferences secure = secure(pending);
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending, secure);
		storage.save(List.of(ORIGINAL));
		final byte[] saved = Files.readAllBytes(file);
		final WorkspaceGitLabEndpoints missingPending = new WorkspaceGitLabEndpoints(file, directory.resolve("missing"), //$NON-NLS-1$
				secure);
		assertThrows(IOException.class, () -> missingPending.save(List.of()));
		assertArrayEquals(saved, Files.readAllBytes(file));
		assertEquals(List.of(ORIGINAL), storage.load());
	}

	@Test
	void partialWriteFailureRestoresStagingFileAndAllowsRetry() throws Exception {
		final Path file = file("partial-write"); //$NON-NLS-1$
		final Path pending = pending(file);
		final ISecurePreferences delegate = secure(pending);
		final AtomicBoolean fail = new AtomicBoolean();
		final ISecurePreferences broken = (ISecurePreferences) Proxy.newProxyInstance(
				ISecurePreferences.class.getClassLoader(), new Class<?>[] { ISecurePreferences.class },
				(proxy, method, args) -> {
					if (fail.get() && method.getName().equals("flush")) { //$NON-NLS-1$
						final long modified = Files.getLastModifiedTime(pending).toMillis();
						Files.writeString(pending, "partial write"); //$NON-NLS-1$
						Files.setLastModifiedTime(pending, FileTime.fromMillis(modified + 1000));
						throw new IOException("Injected partial write"); //$NON-NLS-1$
					}
					try {
						return method.invoke(delegate, args);
					} catch (final InvocationTargetException e) {
						throw e.getCause();
					}
				});
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending, broken);
		storage.save(List.of(ORIGINAL));
		final byte[] saved = Files.readAllBytes(file);
		fail.set(true);
		assertThrows(IOException.class, () -> storage.save(List.of()));
		assertArrayEquals(saved, Files.readAllBytes(file));
		assertArrayEquals(saved, Files.readAllBytes(pending));
		assertEquals(List.of(ORIGINAL), storage.load());
		fail.set(false);
		storage.save(List.of());
		assertEquals(List.of(), reopened("partial-write").load()); //$NON-NLS-1$
	}

	@Test
	void failedMigrationPreservesBothLegacyFormats() throws Exception {
		final IEclipsePreferences prefs = preferences(ORIGINAL);
		prefs.put(PreferenceConstants.P_GITLAB_URL, "https://legacy.example"); //$NON-NLS-1$
		prefs.put(PreferenceConstants.P_GITLAB_TOKEN, "legacy-token"); //$NON-NLS-1$
		final ISecurePreferences shared = secure(directory.resolve("shared")); //$NON-NLS-1$
		shared.node(ORIGINAL.name()).put("token", ORIGINAL.token(), true); //$NON-NLS-1$
		shared.flush();
		final Path file = file("failure"); //$NON-NLS-1$
		final ISecurePreferences broken = failing(secure(pending(file)), "flush", new AtomicBoolean(true)); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending(file), broken);
		assertThrows(IOException.class, () -> GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> shared));
		assertEquals("legacy-token", prefs.get(PreferenceConstants.P_GITLAB_TOKEN, null)); //$NON-NLS-1$
		assertEquals(ORIGINAL.token(), shared.node(ORIGINAL.name()).get("token", null)); //$NON-NLS-1$
		assertFalse(storage.isInitialized());
		assertFalse(Files.exists(file));
	}

	@Test
	void unreadableSharedTokenIsReportedWithoutSavingAnEmptyReplacement() throws Exception {
		final IEclipsePreferences prefs = preferences(ORIGINAL);
		final ISecurePreferences shared = secure(directory.resolve("shared")); //$NON-NLS-1$
		shared.node(ORIGINAL.name()).put("token", ORIGINAL.token(), true); //$NON-NLS-1$
		final ISecurePreferences unreadable = failing(shared, "get", new AtomicBoolean(true)); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints storage = workspace("migration"); //$NON-NLS-1$
		assertThrows(StorageException.class,
				() -> GitLabEndpointsStore.loadEndpoints(prefs, storage, () -> unreadable));
		assertFalse(storage.isInitialized());
		assertFalse(Files.exists(file("migration"))); //$NON-NLS-1$
	}

	@Test
	void workspacePathWithSpacesAndUnicodeKeepsTokensEncrypted() throws Exception {
		final String name = "workspace with spaces \u00fc"; //$NON-NLS-1$
		final WorkspaceGitLabEndpoints storage = workspace(name);
		storage.save(List.of(ORIGINAL));
		assertFalse(Files.readString(file(name)).contains(ORIGINAL.token()));
		assertEquals(List.of(ORIGINAL), reopened(name).load());
	}

	@Test
	void deletionRemovesCredentialsFromThePublishedKeyring() throws Exception {
		final WorkspaceGitLabEndpoints storage = workspace("deleted"); //$NON-NLS-1$
		storage.save(List.of(ORIGINAL));
		storage.save(List.of());
		final Path copy = file("inspection"); //$NON-NLS-1$
		Files.copy(file("deleted"), copy); //$NON-NLS-1$
		assertNoToken(secure(copy));
	}

	private static void assertNoToken(final ISecurePreferences node) throws StorageException {
		assertNull(node.get("token", null)); //$NON-NLS-1$
		for (final String child : node.childrenNames()) {
			assertNoToken(node.node(child));
		}
	}

	@Test
	void savesPreserveProviderMetadata() throws Exception {
		final Path file = file("provider"); //$NON-NLS-1$
		final ISecurePreferences secure = secure(pending(file));
		secure.node("org.eclipse.equinox.security").put("provider-data", "keep", false); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending(file), secure);
		storage.save(List.of(ORIGINAL));
		storage.save(List.of());
		final Path copy = file("provider-copy"); //$NON-NLS-1$
		Files.copy(file, copy);
		assertEquals("keep", secure(copy).node("org.eclipse.equinox.security").get("provider-data", null)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	void tokenlessEndpointsDoNotRequestEncryption() throws Exception {
		final Path file = file("public"); //$NON-NLS-1$
		final ISecurePreferences secure = failing(secure(pending(file)), "put", new AtomicBoolean(true)); //$NON-NLS-1$
		final WorkspaceGitLabEndpoints storage = new WorkspaceGitLabEndpoints(file, pending(file), secure);
		final GitLabEndpoint endpoint = endpoint("Public", ""); //$NON-NLS-1$ //$NON-NLS-2$
		storage.save(List.of(endpoint));
		assertEquals(List.of(endpoint), reopened("public").load()); //$NON-NLS-1$
	}

	@ParameterizedTest
	@ValueSource(strings = { "workspace#one", "workspace%20one" })
	void reservedPathCharactersKeepTheKeyringInItsWorkspace(final String name) throws Exception {
		final WorkspaceGitLabEndpoints storage = workspace(name);
		storage.save(List.of(ORIGINAL));
		assertEquals(List.of(ORIGINAL), reopened(name).load());
	}

	@Test
	void unavailableSharedKeyringReportsLoadFailure() {
		assertThrows(IllegalStateException.class, () -> GitLabEndpointsStore.getSecureEndpointsRoot(null));
	}

	@Test
	void newWorkspaceDoesNotFallBackToNativePasswordProviders() throws Exception {
		final WorkspaceGitLabEndpoints storage = WorkspaceGitLabEndpoints.open(file("no-prompt"), //$NON-NLS-1$
				Map.of(IProviderHints.PROMPT_USER, Boolean.FALSE));
		assertThrows(StorageException.class, () -> storage.save(List.of(ORIGINAL)));
		assertFalse(storage.isInitialized());
		assertFalse(Files.exists(file("no-prompt"))); //$NON-NLS-1$
	}

	@Test
	void unencryptedTokenIsRejectedWithoutPublishing() throws Exception {
		final Path file = file("unencrypted"); //$NON-NLS-1$
		final ISecurePreferences delegate = secure(pending(file));
		final ISecurePreferences storage = plaintextFallback(delegate);
		final WorkspaceGitLabEndpoints endpoints = new WorkspaceGitLabEndpoints(file, pending(file), storage);
		assertThrows(StorageException.class, () -> endpoints.save(List.of(ORIGINAL)));
		assertFalse(endpoints.isInitialized());
		assertFalse(Files.exists(file));
		assertNoToken(delegate);
	}

	private static ISecurePreferences plaintextFallback(final ISecurePreferences delegate) {
		return (ISecurePreferences) Proxy.newProxyInstance(ISecurePreferences.class.getClassLoader(),
				new Class<?>[] { ISecurePreferences.class }, (proxy, method, args) -> {
					if (method.getName().equals("put")) { //$NON-NLS-1$
						args[2] = Boolean.FALSE;
					}
					try {
						final Object value = method.invoke(delegate, args);
						return value instanceof final ISecurePreferences child ? plaintextFallback(child) : value;
					} catch (final InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}

	private WorkspaceGitLabEndpoints workspace(final String name) throws IOException {
		return WorkspaceGitLabEndpoints.open(file(name), STORAGE_OPTIONS);
	}

	private WorkspaceGitLabEndpoints reopened(final String name) throws IOException {
		// A distinct URL bypasses Equinox's process-wide cache to exercise persisted
		// data.
		final Path copy = file(name + UUID.randomUUID());
		Files.copy(file(name), copy);
		return WorkspaceGitLabEndpoints.open(copy, STORAGE_OPTIONS);
	}

	private Path file(final String name) {
		return directory.resolve(name);
	}

	private static Path pending(final Path file) {
		return file.resolveSibling(file.getFileName() + ".pending"); //$NON-NLS-1$
	}

	@SuppressWarnings("deprecation")
	private static ISecurePreferences secure(final Path file) throws IOException {
		return SecurePreferencesFactory.open(file.toFile().toURL(), STORAGE_OPTIONS);
	}

	private IEclipsePreferences preferences(final GitLabEndpoint... endpoints) {
		final IEclipsePreferences prefs = InstanceScope.INSTANCE.getNode("gitlab-store-test-" + UUID.randomUUID()); //$NON-NLS-1$
		preferences.add(prefs);
		for (final GitLabEndpoint endpoint : endpoints) {
			prefs.node("endpoints").node(endpoint.name()).put("url", endpoint.url()); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return prefs;
	}

	private static GitLabEndpoint endpoint(final String name, final String token) {
		return new GitLabEndpoint(name, "https://gitlab.example", token); //$NON-NLS-1$
	}

	private static ISecurePreferences failing(final ISecurePreferences delegate, final String operation,
			final AtomicBoolean fail) {
		return (ISecurePreferences) Proxy.newProxyInstance(ISecurePreferences.class.getClassLoader(),
				new Class<?>[] { ISecurePreferences.class }, (proxy, method, args) -> {
					if (fail.get() && method.getName().equals(operation)) {
						if (operation.equals("flush")) { //$NON-NLS-1$
							throw new IOException("Injected flush failure"); //$NON-NLS-1$
						}
						if (operation.equals("get") || Boolean.TRUE.equals(args[2])) { //$NON-NLS-1$
							throw new StorageException(StorageException.NO_PASSWORD, "Injected storage failure"); //$NON-NLS-1$
						}
					}
					try {
						final Object value = method.invoke(delegate, args);
						return value instanceof final ISecurePreferences child ? failing(child, operation, fail)
								: value;
					} catch (final InvocationTargetException e) {
						throw e.getCause();
					}
				});
	}
}
