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

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.eclipse.fordiac.ide.library.download.ILibraryPackageDownloader;

/**
 * Counts the bytes a downloader receives for a file, also if the download
 * fails: the result of a failed download does not tell them. Only a downloader
 * based on {@code AbstractLibraryPackageDownloader} counts them.
 *
 * <p>
 * This class is not API.
 */
public final class ReceivedBytes {

	// the downloaders must not be kept alive, see SourceIdentities
	private static final Map<ILibraryPackageDownloader, AtomicLong> RECEIVED = Collections
			.synchronizedMap(new WeakHashMap<>());

	private ReceivedBytes() {
		// not to be instantiated
	}

	/**
	 * Starts to count from zero. The data of an earlier download that arrives late,
	 * for example after it was cancelled, is not counted. The caller holds the lock
	 * of the downloader until it has read the counter.
	 *
	 * @param downloader the downloader
	 * @return the counter of its next downloads
	 */
	public static AtomicLong start(final ILibraryPackageDownloader downloader) {
		final AtomicLong counter = new AtomicLong();
		RECEIVED.put(downloader, counter);
		return counter;
	}

	/**
	 * @param downloader the downloader
	 * @return the counter started last, or one that nobody reads if none was
	 *         started
	 */
	public static AtomicLong of(final ILibraryPackageDownloader downloader) {
		return RECEIVED.getOrDefault(downloader, new AtomicLong());
	}
}
