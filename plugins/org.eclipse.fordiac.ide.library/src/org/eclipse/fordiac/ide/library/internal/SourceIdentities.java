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
package org.eclipse.fordiac.ide.library.internal;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;

/**
 * Tells library sources apart, for data that is kept by source: the manifests a
 * source offered and the archives of a source that cannot be used.
 *
 * <p>
 * The name of a downloader is meant for display and two sources can have the
 * same one, so the identity of a source is derived from the class of its
 * downloader, its name and, as far as it is known, its location. A downloader
 * based on {@code AbstractLibraryPackageDownloader} registers the base URI of
 * its source, so that two endpoints with the same name and a different address
 * are different sources. The identity of any other downloader consists of its
 * class and its name only: two of its instances with the same name are not told
 * apart.
 *
 * <p>
 * The location registered never contains user information, query or fragment of
 * the base URI, as these can carry credentials. The identity is a hash and
 * contains none of them.
 *
 * <p>
 * For the same reason two sources of the same class and name whose addresses
 * differ only in such access data are not told apart.
 *
 * <p>
 * This class is not API.
 */
public final class SourceIdentities {

	private static final String SEPARATOR = "\n"; //$NON-NLS-1$

	// The downloaders are created for every lookup of the library sources: they
	// must not be kept alive by the registry. The map is not thread-safe, library
	// sources are used from several jobs.
	private static final Map<ILibraryPackageDownloader, String> LOCATIONS = Collections
			.synchronizedMap(new WeakHashMap<>());

	private SourceIdentities() {
		// not to be instantiated
	}

	/**
	 * Registers the location of the source of a downloader, replacing the location
	 * registered before.
	 *
	 * @param downloader the downloader
	 * @param baseUri    the base URI of its source, with scheme and host
	 */
	public static void register(final ILibraryPackageDownloader downloader, final URI baseUri) {
		LOCATIONS.put(Objects.requireNonNull(downloader), normalize(baseUri));
	}

	/**
	 * Returns the identity of the source of a downloader.
	 *
	 * @param downloader the downloader
	 * @return the SHA-256 hash of the class, the name and the registered location
	 *         of the downloader as hexadecimal text, 64 characters
	 */
	public static String of(final ILibraryPackageDownloader downloader) {
		final String location = LOCATIONS.getOrDefault(downloader, ""); //$NON-NLS-1$
		final String identity = String.join(SEPARATOR, downloader.getClass().getName(),
				Objects.toString(downloader.getName(), ""), location); //$NON-NLS-1$
		try {
			final MessageDigest digest = MessageDigest.getInstance("SHA-256"); //$NON-NLS-1$
			return HexFormat.of().formatHex(digest.digest(identity.getBytes(StandardCharsets.UTF_8)));
		} catch (final NoSuchAlgorithmException e) {
			// every Java platform provides SHA-256
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Scheme, host, port (the default port of the scheme if there is none) and path
	 * of the base URI, without user information, query and fragment. Scheme and
	 * host are not case sensitive, the path ends with a slash.
	 */
	private static String normalize(final URI baseUri) {
		final String scheme = Objects.toString(baseUri.getScheme(), "").toLowerCase(Locale.ROOT); //$NON-NLS-1$
		final String host = Objects.toString(baseUri.getHost(), "").toLowerCase(Locale.ROOT); //$NON-NLS-1$
		final int port = baseUri.getPort() != -1 ? baseUri.getPort() : defaultPort(scheme);
		String path = Objects.toString(baseUri.getRawPath(), ""); //$NON-NLS-1$
		if (!path.endsWith("/")) { //$NON-NLS-1$
			path += "/"; //$NON-NLS-1$
		}
		return scheme + "://" + host + ":" + port + path; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	private static int defaultPort(final String scheme) {
		return switch (scheme) {
		case "https" -> 443; //$NON-NLS-1$
		case "http" -> 80; //$NON-NLS-1$
		default -> -1;
		};
	}
}
