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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;

import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;
import org.eclipse.fordiac.ide.library.internal.SourceIdentities;
import org.junit.jupiter.api.Test;

/**
 * Checks how library sources are told apart by the identity of their
 * downloader.
 */
@SuppressWarnings("static-method")
class SourceIdentitiesTest {

	private static final String LOCATION = "https://example.com/libraries/"; //$NON-NLS-1$

	@Test
	void sameClassNameAndLocationGiveTheSameIdentity() {
		assertEquals(identity(new MockDownloader(), LOCATION), identity(new MockDownloader(), LOCATION));
	}

	@Test
	void anotherLocationGivesAnotherIdentity() {
		final String identity = identity(new MockDownloader(), LOCATION);

		assertNotEquals(identity, identity(new MockDownloader(), "https://example.com/other/")); //$NON-NLS-1$
		assertNotEquals(identity, identity(new MockDownloader(), "https://example.org/libraries/")); //$NON-NLS-1$
		assertNotEquals(identity, identity(new MockDownloader(), "https://example.com:8443/libraries/")); //$NON-NLS-1$
		assertNotEquals(identity, identity(new MockDownloader(), "http://example.com/libraries/")); //$NON-NLS-1$
	}

	@Test
	void anotherNameOrClassGivesAnotherIdentity() {
		final String identity = identity(new MockDownloader(), LOCATION);

		assertNotEquals(identity, identity(new MockDownloader() {
			@Override
			public String getName() {
				return "Other"; //$NON-NLS-1$
			}
		}, LOCATION));
		// the same name, another class
		assertNotEquals(identity, identity(new MockDownloader() {
			// anonymous subclass
		}, LOCATION));
	}

	@Test
	void userInfoQueryAndFragmentDoNotChangeTheIdentity() {
		final String identity = identity(new MockDownloader(), LOCATION);

		assertEquals(identity, identity(new MockDownloader(), "https://user:secret@example.com/libraries/")); //$NON-NLS-1$
		assertEquals(identity, identity(new MockDownloader(), "https://example.com/libraries/?token=secret#top")); //$NON-NLS-1$
	}

	@Test
	void schemeHostPortAndTrailingSlashAreNormalized() {
		final String identity = identity(new MockDownloader(), LOCATION);

		assertEquals(identity, identity(new MockDownloader(), "HTTPS://Example.COM:443/libraries")); //$NON-NLS-1$
	}

	@Test
	void theIdentityContainsNoCredential() {
		final String identity = identity(new MockDownloader(),
				"https://user:secret@example.com/libraries/?token=secret"); //$NON-NLS-1$

		// a SHA-256 hash as hexadecimal text, of which no part of the location can be
		// read
		assertTrue(identity.matches("[0-9a-f]{64}"), identity); //$NON-NLS-1$
		assertFalse(identity.contains("secret")); //$NON-NLS-1$
		assertFalse(identity.contains("user")); //$NON-NLS-1$
	}

	@Test
	void theLocationRegisteredLastIsUsed() {
		final MockDownloader downloader = new MockDownloader();
		final String first = identity(downloader, "https://example.com/first/"); //$NON-NLS-1$

		assertNotEquals(first, identity(downloader, "https://example.com/second/")); //$NON-NLS-1$
	}

	@Test
	void downloadersWithoutLocationAreTheSameSourceIfClassAndNameAreTheSame() {
		// the limit of a downloader that does not register its location
		assertEquals(SourceIdentities.of(new MockDownloader()), SourceIdentities.of(new MockDownloader()));
		assertNotEquals(SourceIdentities.of(new MockDownloader()), identity(new MockDownloader(), LOCATION));
	}

	private static String identity(final ILibraryPackageDownloader downloader, final String location) {
		SourceIdentities.register(downloader, URI.create(location));
		return SourceIdentities.of(downloader);
	}
}
