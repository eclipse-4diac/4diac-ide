/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import org.eclipse.core.runtime.ILog;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;

/**
 * Installs a library archive into the library folder. The archive is extracted
 * and checked in a staging folder on the same file system as the libraries, so
 * that an installed library is only replaced by a complete library.
 * {@link LibraryManager#extractLibrary} calls {@link #extract} without holding
 * a lock and {@link #replaceFolder} while it holds the lock of the library map.
 */
final class LibraryArchiveInstaller {

	/** A library is staged one level deeper, so it is never found as a library. */
	private static final String STAGING_DIRECTORY = ".staging"; //$NON-NLS-1$
	private static final String MACOS_METADATA_FOLDER = "__MACOSX"; //$NON-NLS-1$
	private static final int BUFFER_SIZE = 1024;

	/** Moves a folder. Replaceable, so that a test can let a move fail. */
	@FunctionalInterface
	interface FolderMover {
		void move(Path source, Path target) throws IOException;
	}

	/**
	 * Gives a file the permissions of its copy. Replaceable, so that a test can let
	 * it fail.
	 */
	@FunctionalInterface
	interface PermissionRestorer {
		void restore(Path source, Path target) throws IOException;
	}

	/** A checked library in its own staging folder, which closing deletes. */
	static final class StagedLibrary implements AutoCloseable {
		private final Path staging;
		private final Path folder;
		private final Manifest manifest;

		private StagedLibrary(final Path staging, final Path folder, final Manifest manifest) {
			this.staging = staging;
			this.folder = folder;
			this.manifest = manifest;
		}

		String folderName() {
			return folder.getFileName().toString();
		}

		Path folder() {
			return folder;
		}

		/** @return the checked manifest of the library */
		Manifest manifest() {
			return manifest;
		}

		@Override
		public void close() {
			deleteQuietly(staging);
		}
	}

	/**
	 * The library folder of an entry and the rest of its name, resolved once from
	 * the entry name.
	 */
	private record EntryPath(Path libraryFolder, Path inLibrary) {
	}

	private final Path normalizedLibraryPath;
	private final Path stagingRoot;
	private final FolderMover mover;
	private final PermissionRestorer permissionRestorer;

	LibraryArchiveInstaller(final Path libraryPath, final FolderMover mover) {
		this(libraryPath, mover, LibraryArchiveInstaller::restorePermissions);
	}

	LibraryArchiveInstaller(final Path libraryPath, final FolderMover mover,
			final PermissionRestorer permissionRestorer) {
		normalizedLibraryPath = libraryPath.toAbsolutePath().normalize();
		stagingRoot = normalizedLibraryPath.resolve(STAGING_DIRECTORY);
		this.mover = mover;
		this.permissionRestorer = permissionRestorer;
	}

	/**
	 * Extract the library folder of the archive into a new staging folder and check
	 * it. The installed libraries are not changed.
	 *
	 * @throws IOException if the archive cannot be read or is not one library
	 *                     folder that can be listed and imported as a library
	 */
	StagedLibrary extract(final Path archive) throws IOException {
		Files.createDirectories(stagingRoot);
		final Path staging = Files.createTempDirectory(stagingRoot, "extract-"); //$NON-NLS-1$
		boolean staged = false;
		try {
			final Path folder = extractInto(archive, staging);
			final StagedLibrary library = new StagedLibrary(staging, folder, checkLibrary(folder, archive));
			staged = true;
			return library;
		} finally {
			if (!staged) {
				deleteQuietly(staging);
			}
		}
	}

	private Path extractInto(final Path archive, final Path staging) throws IOException {
		final byte[] buffer = new byte[BUFFER_SIZE];
		// the stream ends without error in a cut local header, so the entries it
		// reads must be the ones of the central directory, as often as listed
		final Map<String, Integer> names;
		final int size;
		try (ZipFile zipFile = new ZipFile(archive.toFile())) {
			names = zipFile.stream().collect(Collectors.toMap(ZipEntry::getName, name -> 1, Integer::sum));
			size = zipFile.size();
		}
		try (InputStream inputStream = Files.newInputStream(archive);
				ZipInputStream zipInputStream = new ZipInputStream(inputStream)) {
			Path stagedFolder = null;
			int count = 0;
			ZipEntry entry;
			while ((entry = zipInputStream.getNextEntry()) != null) {
				final int left = names.getOrDefault(entry.getName(), 0);
				if (left == 0) {
					throw new IOException("Entry is not in the central directory: " + entry.getName()); //$NON-NLS-1$
				}
				names.put(entry.getName(), left - 1);
				count++;
				final EntryPath entryPath = resolveEntry(entry);
				if (entryPath == null) {
					continue;
				}
				if (stagedFolder == null) {
					final String folderName = entryPath.libraryFolder().toString();
					// Windows drops a trailing dot or space, so such a name could be another folder
					if (STAGING_DIRECTORY.equalsIgnoreCase(folderName) || folderName.endsWith(".") //$NON-NLS-1$
							|| folderName.endsWith(" ")) { //$NON-NLS-1$
						throw new IOException("Archive uses a reserved or invalid folder name: " + entry.getName()); //$NON-NLS-1$
					}
					stagedFolder = staging.resolve(folderName);
					Files.createDirectories(stagedFolder);
				} else if (!stagedFolder.getFileName().equals(entryPath.libraryFolder())) {
					// a library is one folder; another folder could be the one of another library
					throw new IOException("Entry is not inside the library folder " + stagedFolder.getFileName() //$NON-NLS-1$
							+ ": " + entry.getName()); //$NON-NLS-1$
				}
				writeEntry(zipInputStream, entry, stagedFolder.resolve(entryPath.inLibrary()), buffer);
			}
			if (count != size) {
				throw new IOException("Archive is incomplete: " + archive.getFileName()); //$NON-NLS-1$
			}
			if (stagedFolder == null) {
				throw new IOException("Archive does not contain a library folder: " + archive.getFileName()); //$NON-NLS-1$
			}
			return stagedFolder;
		}
	}

	/**
	 * Resolve and validate the name of an archive entry. This is the only place
	 * where the name of an entry is resolved.
	 *
	 * @return where the entry belongs, or {@code null} for an entry that is not
	 *         content of a library: the root itself (for example {@code ./}), a
	 *         file in the root of the archive and the {@code __MACOSX} folder
	 * @throws IOException if the name is absolute, has a parent segment, is not a
	 *                     valid path or leads out of the library store
	 */
	private EntryPath resolveEntry(final ZipEntry entry) throws IOException {
		// archives written on Windows may separate the names with a backslash
		final String name = entry.getName().replace('\\', '/');
		if (isUnsafeName(name)) {
			// the name may not lead into another folder, also not if the result is inside
			// the target dir
			throw new IOException("Entry is outside of the target dir: " + entry.getName()); //$NON-NLS-1$
		}
		final Path resolved;
		try {
			resolved = normalizedLibraryPath.resolve(name).normalize();
		} catch (final InvalidPathException e) {
			throw new IOException("Entry has an invalid name: " + entry.getName(), e); //$NON-NLS-1$
		}
		if (!resolved.startsWith(normalizedLibraryPath)) {
			throw new IOException("Entry is outside of the target dir: " + entry.getName()); //$NON-NLS-1$
		}
		final Path relative = normalizedLibraryPath.relativize(resolved);
		if (relative.getNameCount() == 0 || relative.getName(0).toString().isEmpty()
				|| MACOS_METADATA_FOLDER.equals(relative.getName(0).toString())
				|| (relative.getNameCount() == 1 && !isDirectoryEntry(entry))) {
			return null;
		}
		final Path libraryFolder = relative.getName(0);
		return new EntryPath(libraryFolder, libraryFolder.relativize(relative));
	}

	/**
	 * Check the staged library with the rules of the import into a project and of
	 * the library map, so that it can replace an installed library.
	 *
	 * @return the manifest of the library
	 */
	private static Manifest checkLibrary(final Path folder, final Path archive) throws IOException {
		final String message = "Archive does not contain a valid library: " + archive.getFileName(); //$NON-NLS-1$
		final boolean importable;
		final Manifest manifest;
		try {
			importable = LibraryManager.readImportableManifest(folder) != null;
			manifest = LibraryManager.readLibraryManifest(folder);
		} catch (final RuntimeException e) {
			// for example a manifest file with other content than a manifest
			throw new IOException(message, e);
		}
		// the import links the typelib folder, and the record in the library map needs
		// a valid version
		if (!importable || !Files.isDirectory(folder.resolve(LibraryManager.LIB_TYPELIB_FOLDER_NAME))
				|| manifest == null || ManifestHelper.getVersion(manifest, null) == null) {
			throw new IOException(message);
		}
		return manifest;
	}

	private static void writeEntry(final ZipInputStream zipInputStream, final ZipEntry entry, final Path newFile,
			final byte[] buffer) throws IOException {
		if (isDirectoryEntry(entry)) {
			if (!Files.isDirectory(newFile)) {
				Files.createDirectories(newFile);
			}
			return;
		}
		final Path parent = newFile.getParent();
		if (!Files.isDirectory(parent)) {
			Files.createDirectories(parent);
		}
		try (OutputStream fileOutputStream = Files.newOutputStream(newFile)) {
			int len;
			while ((len = zipInputStream.read(buffer)) > 0) {
				fileOutputStream.write(buffer, 0, len);
			}
		}
		LibraryPermission.setPathReadOnly(newFile);
	}

	/**
	 * An entry name with a parent segment ({@code ..}) is never valid: after the
	 * normalization it could name a folder of another library. The same holds for
	 * an absolute name.
	 *
	 * @param name the entry name with slashes as separators
	 */
	private static boolean isUnsafeName(final String name) {
		if (name.startsWith("/") || (name.length() > 1 && name.charAt(1) == ':')) { //$NON-NLS-1$
			return true; // an absolute name is not relative to the library store either
		}
		for (final String segment : name.split("/")) { //$NON-NLS-1$
			if ("..".equals(segment)) { //$NON-NLS-1$
				return true;
			}
		}
		return false;
	}

	/**
	 * Archives written on Windows may end the name of a directory entry with a
	 * backslash.
	 */
	private static boolean isDirectoryEntry(final ZipEntry zipEntry) {
		return zipEntry.isDirectory() || zipEntry.getName().endsWith("\\"); //$NON-NLS-1$
	}

	/**
	 * Replace the installed library folder with the staged one. The caller holds
	 * the lock of the library map. The installed folder is copied to a backup,
	 * deleted, and the staged folder is moved to its name. It is not renamed:
	 * Windows does not rename a folder that the native refresh of the workspace
	 * watches, but it deletes it. If the staged folder cannot be put in place, the
	 * backup is put back. A backup that cannot be put back is kept, which is
	 * logged. It is never merged into a folder that another process created. A
	 * backup is also kept and logged if the permissions of a file could not be put
	 * back. The rollback does not restore the permissions of folders: a folder that
	 * was not deleted keeps the permissions that the deletion gave it, and a
	 * created folder gets the default permissions.
	 *
	 * @return the folder with the backup, which the caller deletes, or {@code null}
	 *         if no library was installed in {@code target}
	 * @throws IOException if the folder could not be replaced
	 */
	Path replaceFolder(final Path staged, final Path target) throws IOException {
		if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
			Files.createDirectories(target.getParent());
			mover.move(staged, target);
			return null;
		}
		// the real name must be the same: Windows has short names and ignores case
		final Path realName = target.toRealPath(LinkOption.NOFOLLOW_LINKS).getFileName();
		if (!realName.toString().equals(target.getFileName().toString())) {
			throw new IOException("Library folder " + target.getFileName() + " is the installed folder " + realName); //$NON-NLS-1$ //$NON-NLS-2$
		}
		Files.createDirectories(stagingRoot);
		final Path backupFolder = Files.createTempDirectory(stagingRoot, "backup-"); //$NON-NLS-1$
		final Path backup = backupFolder.resolve(target.getFileName());
		try {
			copyFolder(target, backup);
		} catch (final IOException | RuntimeException e) {
			// the installed library is not changed yet
			deleteQuietly(backupFolder);
			throw e;
		}
		boolean deleted = false;
		IOException permissionError = null;
		try {
			deleteFolder(target);
			deleted = true;
			mover.move(staged, target);
		} catch (final IOException | RuntimeException e) {
			try {
				if (deleted && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
					// not a rest of the installed library, so the backup is not merged into it
					throw new IOException("Library folder was created by another process: " + target); //$NON-NLS-1$
				}
				if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
					// for example a file of the installed library is in use and was not deleted
					permissionError = copyFolder(backup, target);
				} else {
					mover.move(backup, target);
				}
			} catch (final IOException | RuntimeException restoreError) {
				e.addSuppressed(restoreError);
				ILog.get().error("The previous library folder could not be restored, it is kept in " + backup, //$NON-NLS-1$
						restoreError);
				throw e;
			}
			if (permissionError != null) {
				e.addSuppressed(permissionError);
				ILog.get().error("The permissions of the restored library folder are incomplete, the backup is kept in " //$NON-NLS-1$
						+ backup, permissionError);
				throw e;
			}
			deleteQuietly(backupFolder);
			throw e;
		}
		return backupFolder;
	}

	/**
	 * Copy a folder with its content. A file that is already in the target is kept,
	 * so that a partly deleted folder can be completed. It gets the permissions of
	 * its copy, because the deletion made it editable. Links to files are copied as
	 * links, a junction is not copied: it fails before the library is changed.
	 *
	 * @return the error of the files whose permissions could not be set, or
	 *         {@code null}; their content is copied anyway
	 */
	private IOException copyFolder(final Path source, final Path target) throws IOException {
		final IOException permissionError = new IOException("Could not restore the permissions in " + target); //$NON-NLS-1$
		Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs)
					throws IOException {
				if (attrs.isOther() || attrs.isSymbolicLink()) {
					// a junction is no symbolic link, its target is not part of the library
					throw new IOException("Library folder contains a link: " + dir); //$NON-NLS-1$
				}
				Files.createDirectories(target.resolve(source.relativize(dir)));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
				final Path copy = target.resolve(source.relativize(file));
				if (!Files.exists(copy, LinkOption.NOFOLLOW_LINKS)) {
					Files.copy(file, copy, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
				} else if (!attrs.isSymbolicLink()) {
					try {
						permissionRestorer.restore(file, copy);
					} catch (final IOException | RuntimeException e) {
						permissionError.addSuppressed(e);
					}
				}
				return FileVisitResult.CONTINUE;
			}
		});
		return permissionError.getSuppressed().length == 0 ? null : permissionError;
	}

	/**
	 * Give a file the permissions of its copy: the POSIX permissions, or else the
	 * read-only attribute. Links are not followed.
	 */
	private static void restorePermissions(final Path source, final Path target) throws IOException {
		final PosixFileAttributeView posix = Files.getFileAttributeView(target, PosixFileAttributeView.class,
				LinkOption.NOFOLLOW_LINKS);
		if (posix != null) {
			posix.setPermissions(Files.getPosixFilePermissions(source, LinkOption.NOFOLLOW_LINKS));
			return;
		}
		final DosFileAttributeView dos = Files.getFileAttributeView(target, DosFileAttributeView.class,
				LinkOption.NOFOLLOW_LINKS);
		if (dos != null) {
			dos.setReadOnly(
					Files.readAttributes(source, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isReadOnly());
		}
	}

	/** Delete a folder with its content and log if that is not possible. */
	static void deleteQuietly(final Path folder) {
		try {
			deleteFolder(folder);
		} catch (final IOException e) {
			ILog.get().warn("Could not delete " + folder, e); //$NON-NLS-1$
		}
	}

	/**
	 * Delete a folder with its content. The walk does not follow links.
	 */
	private static void deleteFolder(final Path folder) throws IOException {
		if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
			Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs)
						throws IOException {
					if (attrs.isOther() || attrs.isSymbolicLink()) {
						// delete the link only, never what is reachable through it
						Files.delete(dir);
						return FileVisitResult.SKIP_SUBTREE;
					}
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
					if (!attrs.isSymbolicLink()) {
						// the permissions of the target of a link stay as they are
						LibraryPermission.setPathEditable(file);
					}
					Files.delete(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(final Path dir, final IOException exc) throws IOException {
					LibraryPermission.setPathEditable(dir);
					Files.delete(dir);
					return FileVisitResult.CONTINUE;
				}
			});
		}
	}
}
