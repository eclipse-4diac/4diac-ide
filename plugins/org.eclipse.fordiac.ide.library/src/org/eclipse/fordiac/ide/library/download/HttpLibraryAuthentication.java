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
package org.eclipse.fordiac.ide.library.download;

import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

import org.eclipse.fordiac.ide.library.Messages;

/**
 * Authentication for one HTTP library source, independent of its resource
 * layout.
 */
@FunctionalInterface
public interface HttpLibraryAuthentication {

	/** Adds credentials to a request for the configured HTTPS origin. */
	void apply(HttpRequest.Builder request);

	/** @return whether this authentication method requires HTTPS */
	default boolean requiresHttps() {
		return true;
	}

	/** @return authentication for a public source */
	static HttpLibraryAuthentication none() {
		return new HttpLibraryAuthentication() {
			@Override
			public void apply(final HttpRequest.Builder request) {
				// Public sources do not send credentials.
			}

			@Override
			public boolean requiresHttps() {
				return false;
			}
		};
	}

	/**
	 * Creates Basic authentication using UTF-8 credentials.
	 *
	 * @param username user name, without colons or control characters
	 * @param password password, without control characters
	 * @return authentication bound to these credentials
	 */
	static HttpLibraryAuthentication basic(final String username, final String password) {
		Objects.requireNonNull(username);
		Objects.requireNonNull(password);
		if (username.isBlank() || username.indexOf(':') >= 0 || username.chars().anyMatch(Character::isISOControl)
				|| password.chars().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException(Messages.HttpLibrarySource_InvalidCredentials);
		}
		final String authorization = "Basic " + Base64.getEncoder() //$NON-NLS-1$
				.encodeToString((username + ':' + password).getBytes(StandardCharsets.UTF_8));
		return request -> request.header("Authorization", authorization); //$NON-NLS-1$
	}
}
