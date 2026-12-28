/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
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

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

/**
 * The locks that keep the catalogue and the installation from using the same
 * archive file at the same time.
 *
 * <p>
 * The catalogue and the installation download the archive of a library version
 * to the same file of the download folder
 * ({@code <name>-<version>/<name>-<version>.zip} for downloaders based on
 * {@code AbstractLibraryPackageDownloader}). Whoever downloads such an archive
 * holds the lock of the library name until it has finished with the file. The
 * version is not part of the key, as the installation may only learn it from
 * the download. The installation holds the lock while it downloads and extracts
 * the archive and replaces the installed folder, not for the import. The
 * catalogue, if it may read archives, holds it for the whole lookup of the
 * manifest of one version: the cached manifest, the download of the manifest
 * and, if there is none, of the archive, and the wait for the downloader.
 *
 * <p>
 * The locks are a fixed number of stripes: the name is mapped to one of them
 * ignoring its case, as a file system may do. Names that share a stripe only
 * wait for each other. No thread holds more than one stripe. The locks are
 * fair: waiting threads get a stripe in the order they arrived, apart from the
 * short gap between two checks of the progress monitor. So the installation is
 * not overtaken for every version by the catalogue, which takes the stripe
 * again for the next version.
 *
 * <p>
 * This class is not API.
 */
public final class ArchiveLocks {

	private static final int STRIPES = 256;

	private static final long POLL_INTERVAL_MILLIS = 100;

	private static final ReentrantLock[] LOCKS = new ReentrantLock[STRIPES];

	static {
		for (int i = 0; i < LOCKS.length; i++) {
			LOCKS[i] = new ReentrantLock(true);
		}
	}

	/** A held lock, released by {@link #close()}. */
	public interface Held extends AutoCloseable {
		@Override
		void close();
	}

	/**
	 * Wait for the lock of a library name and take it. The progress monitor is
	 * checked while waiting.
	 *
	 * @param symbolicName the name of the library
	 * @param monitor      the progress monitor of the operation, may be
	 *                     {@code null}
	 * @return the held lock, to be closed by the caller
	 * @throws OperationCanceledException if the operation is cancelled or the
	 *                                    thread is interrupted while waiting
	 */
	public static Held lock(final String symbolicName, final IProgressMonitor monitor)
			throws OperationCanceledException {
		final ReentrantLock lock = LOCKS[String.valueOf(symbolicName).toLowerCase(Locale.ROOT).hashCode()
				& (STRIPES - 1)];
		try {
			while (!lock.tryLock(POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS)) {
				if (monitor != null && monitor.isCanceled()) {
					throw new OperationCanceledException();
				}
			}
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new OperationCanceledException();
		}
		return lock::unlock;
	}

	private ArchiveLocks() {
		// not to be instantiated
	}
}
