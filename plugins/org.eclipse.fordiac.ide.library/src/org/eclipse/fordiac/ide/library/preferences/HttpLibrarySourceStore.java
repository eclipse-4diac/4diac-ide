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
package org.eclipse.fordiac.ide.library.preferences;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.eclipse.core.runtime.Platform;
import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.eclipse.equinox.security.storage.StorageException;
import org.eclipse.equinox.security.storage.provider.IProviderHints;
import org.eclipse.fordiac.ide.library.Messages;
import org.osgi.framework.FrameworkUtil;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;

/** Stores a complete source configuration in a workspace-owned keyring. */
public final class HttpLibrarySourceStore {

	private static final String SOURCES = "sources"; //$NON-NLS-1$
	private static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).disableJdkUnsafe().create();
	private static HttpLibrarySourceStore instance;
	private static final AtomicLong REVISION = new AtomicLong();
	private final Path file;
	private final Path pending;
	private final ISecurePreferences storage;

	public static synchronized HttpLibrarySourceStore getDefault() throws IOException {
		if (instance == null) {
			final Path location = Platform.getStateLocation(FrameworkUtil.getBundle(HttpLibrarySourceStore.class))
					.append("http-library-sources").toFile().toPath(); //$NON-NLS-1$
			instance = new HttpLibrarySourceStore(location, Map.of());
		}
		return instance;
	}

	/** Opens a store with optional Equinox password-provider hints. */
	public HttpLibrarySourceStore(final Path file, final Map<String, ?> options) throws IOException {
		this.file = file.toAbsolutePath();
		pending = this.file.resolveSibling(file.getFileName() + ".pending"); //$NON-NLS-1$
		Files.createDirectories(this.file.getParent());
		if (Files.exists(this.file)) {
			Files.copy(this.file, pending, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
		} else {
			Files.deleteIfExists(pending);
		}
		final Map<String, Object> hints = new HashMap<>(options);
		// Native Linux and macOS providers replace an OS-wide secret for new keyrings.
		hints.putIfAbsent(IProviderHints.REQUIRED_MODULE_ID, "org.eclipse.equinox.security.ui.defaultPasswordProvider"); //$NON-NLS-1$
		storage = SecurePreferencesFactory.open(storageURL(pending), hints);
	}

	public synchronized List<HttpLibrarySource> load() throws IOException {
		try {
			final String json = storage.get(SOURCES, null);
			if (json == null) {
				return List.of();
			}
			return validate(Arrays.asList(GSON.fromJson(json, HttpLibrarySource[].class)));
		} catch (final StorageException e) {
			throw new IOException(Messages.HttpLibrarySource_LoadFailed, e);
		} catch (final RuntimeException e) {
			// Parser exceptions can include the decrypted configuration.
			throw new IOException(Messages.HttpLibrarySource_LoadFailed);
		}
	}

	public synchronized void save(final List<HttpLibrarySource> sources) throws IOException {
		final List<HttpLibrarySource> validated = validate(sources);
		try {
			final String previous = storage.get(SOURCES, null);
			final boolean previouslyEncrypted = previous != null && storage.isEncrypted(SOURCES);
			try {
				final boolean encrypt = validated.stream().anyMatch(HttpLibrarySource::authenticated);
				storage.put(SOURCES, GSON.toJson(validated), encrypt);
				if (encrypt && !storage.isEncrypted(SOURCES)) {
					throw new StorageException(StorageException.NO_PASSWORD,
							Messages.HttpLibrarySource_EncryptionRequired);
				}
				storage.flush();
				publish();
				REVISION.incrementAndGet();
			} catch (final IOException | StorageException | RuntimeException e) {
				try {
					if (previous == null) {
						storage.remove(SOURCES);
					} else {
						storage.put(SOURCES, previous, previouslyEncrypted);
					}
					if (Files.exists(file)) {
						Files.copy(file, pending, StandardCopyOption.REPLACE_EXISTING,
								StandardCopyOption.COPY_ATTRIBUTES);
					}
				} catch (final IOException | StorageException | RuntimeException rollback) {
					e.addSuppressed(rollback);
				}
				throw new IOException(Messages.HttpLibrarySource_SaveFailed, e);
			}
		} catch (final StorageException e) {
			throw new IOException(Messages.HttpLibrarySource_SaveFailed, e);
		}
	}

	public static long revision() {
		return REVISION.get();
	}

	private static List<HttpLibrarySource> validate(final List<HttpLibrarySource> sources) {
		final List<HttpLibrarySource> copy = List.copyOf(sources);
		final var names = new HashSet<String>();
		for (final HttpLibrarySource source : copy) {
			if (!names.add(source.name())) {
				throw new IllegalArgumentException(Messages.HttpLibrarySource_DuplicateName);
			}
		}
		return copy;
	}

	private void publish() throws IOException {
		final Path temporary = Files.createTempFile(file.getParent(), ".http-sources-", ".tmp"); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			// Preserve Equinox's cached file and modification time.
			Files.copy(pending, temporary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
			Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	@SuppressWarnings("deprecation")
	private static URL storageURL(final Path file) throws IOException {
		// Equinox writes getPath() literally. Read the same path without URL decoding.
		return new URL(null, "file:/", new URLStreamHandler() { //$NON-NLS-1$
			@Override
			protected void parseURL(final URL url, final String spec, final int start, final int limit) {
				setURL(url, "file", "", -1, null, null, file.toUri().getPath(), null, null); //$NON-NLS-1$ //$NON-NLS-2$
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
						return new FileInputStream(file.toFile());
					}
				};
			}
		});
	}
}
