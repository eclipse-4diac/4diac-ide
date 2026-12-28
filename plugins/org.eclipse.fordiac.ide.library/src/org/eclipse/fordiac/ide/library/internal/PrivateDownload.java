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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

/**
 * An archive that was downloaded to the download folder, moved away from the
 * file the catalogue uses, so that the caller can use it without holding the
 * lock of the library name, see {@link ArchiveLocks}.
 *
 * <p>
 * The archive is downloaded to a file that the catalogue downloads to and
 * deletes as well. {@link #take} downloads under the lock and moves the file
 * into a folder of its own, next to it, before it releases the lock. The caller
 * then reads or extracts the file, for example to import the library, and
 * closes this object, which deletes the file and the folder. The lock is not
 * held for this: linking the library needs a workspace rule, and a builder can
 * wait for this lock while it holds one. Nothing else in the download folder of
 * the version, such as the manifests cached for the sources, is touched.
 *
 * <p>
 * This class is not API.
 */
public final class PrivateDownload implements AutoCloseable {

	/** The download of an archive to the download folder. */
	@FunctionalInterface
	public interface Download {
		/**
		 * @return the downloaded file, or {@code null} if there is none
		 * @throws IOException if the download fails
		 */
		Path get() throws IOException;
	}

	private final Path folder;
	private final Path file;

	private PrivateDownload(final Path folder, final Path file) {
		this.folder = folder;
		this.file = file;
	}

	/**
	 * Download an archive while holding the lock of the library name and keep it
	 * for the caller.
	 *
	 * @param symbolicName the name of the library, see {@link ArchiveLocks}
	 * @param monitor      the progress monitor of the operation, checked while
	 *                     waiting for the lock, may be {@code null}
	 * @param download     downloads the archive to the download folder
	 * @return the archive, to be closed by the caller, or {@code null} if the
	 *         download returned no file
	 * @throws IOException                if the download or the move fails
	 * @throws OperationCanceledException if the operation is cancelled while
	 *                                    waiting for the lock
	 */
	public static PrivateDownload take(final String symbolicName, final IProgressMonitor monitor,
			final Download download) throws IOException {
		try (ArchiveLocks.Held lock = ArchiveLocks.lock(symbolicName, monitor)) {
			final Path shared = download.get();
			if (shared == null) {
				return null;
			}
			final Path folder = Files.createTempDirectory(shared.toAbsolutePath().getParent(), ".install-"); //$NON-NLS-1$
			try {
				return new PrivateDownload(folder, Files.move(shared, folder.resolve(shared.getFileName())));
			} catch (final IOException | RuntimeException e) {
				delete(folder);
				throw e;
			}
		}
	}

	/**
	 * @return the archive, a file of the folder of this object
	 */
	public Path file() {
		return file;
	}

	/** Delete the archive and its folder. */
	@Override
	public void close() {
		delete(folder);
	}

	private static void delete(final Path folder) {
		try (Stream<Path> files = Files.walk(folder)) {
			files.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (final IOException e) {
					// the file stays in the download folder, nothing reads it
					ILog.get().warn("Cannot delete the downloaded file " + path, e); //$NON-NLS-1$
				}
			});
		} catch (final IOException e) {
			// the folder stays in the download folder, nothing reads it
			ILog.get().warn("Cannot delete the download folder " + folder, e); //$NON-NLS-1$
		}
	}
}
