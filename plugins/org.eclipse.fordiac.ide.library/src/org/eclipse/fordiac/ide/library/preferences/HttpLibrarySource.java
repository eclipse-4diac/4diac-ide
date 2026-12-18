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

import java.net.URI;
import java.util.Objects;

import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.download.HttpLibraryAuthentication;
import org.eclipse.fordiac.ide.library.download.HttpLibraryDownloader;
import org.eclipse.fordiac.ide.library.download.LibraryPackageTransport;

/**
 * An immutable source configuration; credentials are omitted from its text
 * representation.
 */
public record HttpLibrarySource(String name, String url, boolean authenticated, String username, String password) {

	public HttpLibrarySource {
		name = Objects.requireNonNull(name).strip();
		url = Objects.requireNonNull(url).strip();
		username = Objects.requireNonNull(username);
		password = Objects.requireNonNull(password);
		if (name.isEmpty() || name.chars().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException(Messages.HttpLibrarySource_InvalidName);
		}
		final URI uri;
		try {
			uri = URI.create(url);
		} catch (final IllegalArgumentException e) {
			throw new IllegalArgumentException(Messages.HttpLibrarySource_InvalidUrl);
		}
		if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
				|| uri.getRawFragment() != null || !("http".equalsIgnoreCase(uri.getScheme()) //$NON-NLS-1$
						|| "https".equalsIgnoreCase(uri.getScheme()))) { //$NON-NLS-1$
			throw new IllegalArgumentException(Messages.HttpLibrarySource_InvalidUrl);
		}
		if (authenticated) {
			if (!"https".equalsIgnoreCase(uri.getScheme())) { //$NON-NLS-1$
				throw new IllegalArgumentException(Messages.HttpLibrarySource_RequiresHttps);
			}
			HttpLibraryAuthentication.basic(username, password);
		} else {
			username = ""; //$NON-NLS-1$
			password = ""; //$NON-NLS-1$
		}
		if (!url.endsWith("/")) { //$NON-NLS-1$
			url += '/';
		}
	}

	public HttpLibraryDownloader createDownloader() {
		return createDownloader(LibraryPackageTransport.getDefault());
	}

	public HttpLibraryDownloader createDownloader(final LibraryPackageTransport transport) {
		return new HttpLibraryDownloader(name, url,
				authenticated ? HttpLibraryAuthentication.basic(username, password) : HttpLibraryAuthentication.none(),
				transport);
	}

	@Override
	public String toString() {
		return name;
	}
}
