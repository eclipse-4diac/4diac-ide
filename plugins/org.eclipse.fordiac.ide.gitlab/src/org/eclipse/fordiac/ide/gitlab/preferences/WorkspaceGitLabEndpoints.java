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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.eclipse.equinox.security.storage.StorageException;
import org.eclipse.equinox.security.storage.provider.IProviderHints;
import org.eclipse.fordiac.ide.gitlab.Messages;

/** Workspace-local endpoint configuration with encrypted tokens. */
final class WorkspaceGitLabEndpoints {

	private static final String CURRENT = "current"; //$NON-NLS-1$
	private static final String ENDPOINTS = "endpoints"; //$NON-NLS-1$
	private static final String URL_KEY = "url"; //$NON-NLS-1$
	private static final String TOKEN_KEY = "token"; //$NON-NLS-1$

	private final Path file;
	private final Path pendingFile;
	private final ISecurePreferences storage;

	static WorkspaceGitLabEndpoints open(final Path file, final Map<String, ?> options) throws IOException {
		final Path pendingFile = file.resolveSibling(file.getFileName() + ".pending"); //$NON-NLS-1$
		Files.createDirectories(file.getParent());
		if (Files.exists(file)) {
			Files.copy(file, pendingFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
		} else {
			Files.deleteIfExists(pendingFile);
		}
		final Map<String, Object> storageOptions = new HashMap<>(options);
		// Native Linux and macOS providers share one OS-wide secret across keyrings.
		storageOptions.putIfAbsent(IProviderHints.REQUIRED_MODULE_ID,
				"org.eclipse.equinox.security.ui.defaultPasswordProvider"); //$NON-NLS-1$
		return new WorkspaceGitLabEndpoints(file, pendingFile,
				SecurePreferencesFactory.open(toStorageURL(pendingFile), storageOptions));
	}

	@SuppressWarnings("deprecation")
	static URL toStorageURL(final Path file) throws IOException {
		// Equinox writes URL.getPath() literally; the standard file handler decodes it
		// when reading. Keep both operations on the same path, including %, # and ?.
		return new URL(null, "file:/", new URLStreamHandler() { //$NON-NLS-1$
			@Override
			protected void parseURL(final URL url, final String spec, final int start, final int limit) {
				setURL(url, "file", "", -1, null, null, file.toFile().toURI().getPath(), null, null); //$NON-NLS-1$ //$NON-NLS-2$
			}

			@Override
			protected URLConnection openConnection(final URL url) {
				return new URLConnection(url) {
					@Override
					public void connect() {
						connected = true;
					}

					@Override
					public InputStream getInputStream() throws IOException {
						return new java.io.FileInputStream(file.toFile());
					}
				};
			}
		});
	}

	WorkspaceGitLabEndpoints(final Path file, final Path pendingFile, final ISecurePreferences storage) {
		this.file = file;
		this.pendingFile = pendingFile;
		this.storage = storage;
	}

	boolean isInitialized() throws StorageException {
		return storage.get(CURRENT, null) != null;
	}

	List<GitLabEndpoint> load() throws StorageException {
		final String current = storage.get(CURRENT, null);
		if (current == null) {
			return List.of();
		}
		final ISecurePreferences endpoints = storage.node(current);
		final String[] names = endpoints.childrenNames();
		Arrays.sort(names, String.CASE_INSENSITIVE_ORDER);
		final List<GitLabEndpoint> result = new ArrayList<>();
		for (final String name : names) {
			final ISecurePreferences endpoint = endpoints.node(name);
			result.add(new GitLabEndpoint(name, endpoint.get(URL_KEY, ""), endpoint.get(TOKEN_KEY, ""))); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return result;
	}

	synchronized void save(final List<GitLabEndpoint> endpoints) throws StorageException, IOException {
		final String previous = storage.get(CURRENT, null);
		final List<GitLabEndpoint> previousEndpoints = load();
		final String revision = ENDPOINTS + '/' + UUID.randomUUID();
		boolean previousRemoved = false;
		try {
			write(revision, endpoints);
			storage.put(CURRENT, revision, false);
			if (previous != null) {
				storage.node(previous).removeNode();
				previousRemoved = true;
			}
			flush();
			publish();
		} catch (final StorageException | IOException | RuntimeException e) {
			try {
				if (previous == null) {
					storage.remove(CURRENT);
				} else {
					if (previousRemoved) {
						write(previous, previousEndpoints);
					}
					storage.put(CURRENT, previous, false);
				}
				storage.node(revision).removeNode();
			} catch (final StorageException | RuntimeException rollbackFailure) {
				e.addSuppressed(rollbackFailure);
			}
			throw e;
		}
	}

	private void write(final String revision, final List<GitLabEndpoint> endpoints) throws StorageException {
		final ISecurePreferences next = storage.node(revision);
		for (final GitLabEndpoint endpoint : endpoints) {
			final ISecurePreferences node = next.node(endpoint.name());
			node.put(URL_KEY, endpoint.url(), false);
			if (!endpoint.token().isEmpty()) {
				node.put(TOKEN_KEY, endpoint.token(), true);
				if (!node.isEncrypted(TOKEN_KEY)) {
					throw new StorageException(StorageException.NO_PASSWORD,
							Messages.GitLabEndpointsStore_encryption_required);
				}
			}
		}
	}

	private void flush() throws IOException {
		try {
			storage.flush();
		} catch (final IOException e) {
			if (Files.exists(file)) {
				try {
					Files.copy(file, pendingFile, StandardCopyOption.REPLACE_EXISTING,
							StandardCopyOption.COPY_ATTRIBUTES);
				} catch (final IOException restoreFailure) {
					e.addSuppressed(restoreFailure);
				}
			}
			throw e;
		}
	}

	private void publish() throws IOException {
		// Keep Equinox's cached file in place so its modification-time check stays
		// valid.
		final Path publication = Files.createTempFile(file.getParent(), ".gitlab-endpoints-", ".tmp"); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			Files.copy(pendingFile, publication, StandardCopyOption.REPLACE_EXISTING,
					StandardCopyOption.COPY_ATTRIBUTES);
			Files.move(publication, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (final IOException e) {
			try {
				Files.deleteIfExists(publication);
			} catch (final IOException cleanupFailure) {
				e.addSuppressed(cleanupFailure);
			}
			throw e;
		}
	}
}
