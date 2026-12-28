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
 *   Andrii Kozhushko - tests for the replacement of an installed library
 *   Andrii Kozhushko - tests for the limits of the extraction
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryPermission;
import org.eclipse.fordiac.ide.library.Messages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.osgi.framework.Version;

/**
 * Extracting a library archive must only touch the folder of that library, must
 * leave the extracted libraries as they were if it fails, and must only accept
 * an archive that is a library. Archives are generated here, so the tests do
 * not depend on binary fixtures.
 */
class LibraryExtractTest {
	private static final String UNRELATED = "test01-1.0.0"; //$NON-NLS-1$
	private static final String LIBRARY = "extracttest-1.0.0"; //$NON-NLS-1$
	private static final String ANOTHER = "another-1.0.0"; //$NON-NLS-1$
	private static final String XML_DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"; //$NON-NLS-1$
	private static final String MANIFEST = manifest("Library", product("extracttest", versionInfo("1.0.0"))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	private static final List<String> WELL_FORMED = List.of(LIBRARY + "/", LIBRARY + "/MANIFEST.MF", //$NON-NLS-1$ //$NON-NLS-2$
			LIBRARY + "/typelib/"); //$NON-NLS-1$
	private static final String MAX_EXTRACTED_BYTES = "org.eclipse.fordiac.ide.library.maxExtractedBytes"; //$NON-NLS-1$
	private static final String MAX_EXTRACTED_ENTRIES = "org.eclipse.fordiac.ide.library.maxExtractedEntries"; //$NON-NLS-1$
	/** the most entries of an archive that are extracted by default */
	private static final int MAX_ENTRIES = 100_000;
	private static final String MOVE_FAILURE = "simulated failure of a move"; //$NON-NLS-1$
	private static final String PERMISSION_FAILURE = "simulated failure of a permission"; //$NON-NLS-1$
	/**
	 * The installer of library archives is internal to the library bundle. This
	 * test bundle is no fragment of it, so the tests reach it through reflection.
	 */
	private static final String INSTALLER = LibraryManager.class.getPackageName() + ".LibraryArchiveInstaller"; //$NON-NLS-1$

	private Path tempDir;

	@BeforeEach
	void setup() throws Exception {
		tempDir = Files.createTempDirectory("extracttest"); //$NON-NLS-1$
		LibraryTestFixtures.extract(UNRELATED);
	}

	@AfterEach
	void cleanup() throws Exception {
		deleteTree(getLibraryFolder().resolve(LIBRARY));
		deleteTree(getLibraryFolder().resolve(ANOTHER));
		deleteTree(getLibraryFolder().resolve(".staging")); //$NON-NLS-1$
		deleteTree(tempDir);
		LibraryTestFixtures.removeFixtureLibraries();
	}

	@Test
	void extractsOnlyTheLibraryFolder() throws Exception {
		final Path archive = createArchive("plain.zip", WELL_FORMED); //$NON-NLS-1$

		final URI uri = LibraryManager.INSTANCE.extractLibrary(archive, null, false, false);

		assertTrue(uri.toString().endsWith(LIBRARY));
		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertTrue(Files.isDirectory(getLibraryFolder().resolve(UNRELATED)), "an unrelated library must stay"); //$NON-NLS-1$
	}

	@Test
	void ignoresAnEntryThatNamesTheLibraryRoot() throws Exception {
		// first entry "./": resolves to the library root and used to delete the whole
		// library store
		final List<String> entries = new ArrayList<>(List.of("./")); //$NON-NLS-1$
		entries.addAll(WELL_FORMED);
		final Path archive = createArchive("root.zip", entries); //$NON-NLS-1$

		final URI uri = LibraryManager.INSTANCE.extractLibrary(archive, null, false, false);

		assertTrue(Files.isDirectory(getLibraryFolder().resolve(UNRELATED)),
				"an unrelated library must not be deleted by an archive with a './' entry"); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertTrue(uri.toString().endsWith(LIBRARY), uri.toString());
	}

	@Test
	void usesTheTopLevelFolderWhenTheFirstEntryIsAFile() throws Exception {
		final Path archive = createArchive("file-first.zip", List.of(LIBRARY + "/MANIFEST.MF", LIBRARY + "/typelib/")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final URI uri = LibraryManager.INSTANCE.extractLibrary(archive, null, false, false);

		assertTrue(uri.toString().endsWith(LIBRARY), uri.toString());
		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertTrue(Files.isDirectory(getLibraryFolder().resolve(UNRELATED)));
	}

	@Test
	void rejectsEntriesOutsideTheLibraryStore() throws Exception {
		final Path archive = createArchive("escape.zip", List.of("../outside.txt")); //$NON-NLS-1$ //$NON-NLS-2$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isDirectory(getLibraryFolder().resolve(UNRELATED)));
		assertFalse(Files.exists(getLibraryFolder().getParent().resolve("outside.txt"))); //$NON-NLS-1$
	}

	@Test
	void rejectsAnAbsoluteEntryName() throws Exception {
		// an absolute name that points into the folder of another library
		final String absolute = getLibraryFolder().resolve(UNRELATED).resolve("new.txt").toString().replace('\\', '/'); //$NON-NLS-1$
		final Path archive = createArchive("absolute.zip", List.of(absolute, LIBRARY + "/MANIFEST.MF")); //$NON-NLS-1$ //$NON-NLS-2$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(UNRELATED).resolve("MANIFEST.MF")), //$NON-NLS-1$
				"the unrelated library must stay as it was"); //$NON-NLS-1$
		assertFalse(Files.exists(getLibraryFolder().resolve(UNRELATED).resolve("new.txt"))); //$NON-NLS-1$
	}

	@Test
	void ignoresFilesInTheArchiveRootAndMacMetadata() throws Exception {
		final List<String> entries = new ArrayList<>(List.of("./", "LICENSE", "__MACOSX/", "__MACOSX/._" + LIBRARY)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		entries.addAll(WELL_FORMED);
		final Path archive = createArchive("loose.zip", entries); //$NON-NLS-1$

		final URI uri = LibraryManager.INSTANCE.extractLibrary(archive, null, false, false);

		assertTrue(uri.toString().endsWith(LIBRARY), uri.toString());
		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertFalse(Files.exists(getLibraryFolder().resolve("LICENSE"))); //$NON-NLS-1$
		assertFalse(Files.exists(getLibraryFolder().resolve("__MACOSX"))); //$NON-NLS-1$
	}

	@Test
	void rejectsAnEntryThatLeadsIntoAnotherLibraryWithParentSegments() throws Exception {
		// resolves to the folder of the unrelated library and must neither delete nor
		// change it
		final Path archive = createArchive("detour.zip", //$NON-NLS-1$
				List.of(LIBRARY + "/../" + UNRELATED + "/new.txt", LIBRARY + "/MANIFEST.MF")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(UNRELATED).resolve("MANIFEST.MF")), //$NON-NLS-1$
				"the unrelated library must stay as it was"); //$NON-NLS-1$
		assertFalse(Files.exists(getLibraryFolder().resolve(UNRELATED).resolve("new.txt"))); //$NON-NLS-1$
	}

	@Test
	void treatsAnEntryEndingWithABackslashAsDirectory() throws Exception {
		// archives written on Windows may separate the names with a backslash
		final String top = LIBRARY + "\\"; //$NON-NLS-1$
		final Path archive = createArchive("backslash.zip", //$NON-NLS-1$
				List.of(top, top + "MANIFEST.MF", top + "typelib" + "\\")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final URI uri = LibraryManager.INSTANCE.extractLibrary(archive, null, false, false);

		assertTrue(uri.toString().endsWith(LIBRARY), uri.toString());
		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertTrue(Files.isDirectory(getLibraryFolder().resolve(LIBRARY).resolve("typelib"))); //$NON-NLS-1$
	}

	@Test
	void keepsTheInstalledLibraryWhenALaterEntryFails() throws Exception {
		final Path library = installLibraryWithOldFile();
		// the new version fails at its last entry, after its other files were written:
		// a second
		// top-level folder could be the folder of another library
		final List<String> broken = new ArrayList<>(WELL_FORMED);
		broken.add(LIBRARY + "/new.txt"); //$NON-NLS-1$
		broken.add(ANOTHER + "/new.txt"); //$NON-NLS-1$
		final Path archive = createArchive("broken.zip", broken); //$NON-NLS-1$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isRegularFile(library.resolve("old.txt")), "the installed library must stay as it was"); //$NON-NLS-1$ //$NON-NLS-2$
		assertFalse(Files.exists(library.resolve("new.txt"))); //$NON-NLS-1$
		assertFalse(Files.exists(getLibraryFolder().resolve(ANOTHER)));
		assertNoStagingLeft();
	}

	@Test
	void keepsTheInstalledLibraryWhenTheContentOfAnEntryIsCorrupt() throws Exception {
		final byte[] before = Files.readAllBytes(installLibraryWithOldFile().resolve("old.txt")); //$NON-NLS-1$
		// the archive ends in the middle of the data of its last entry
		final Path complete = tempDir.resolve("complete.zip"); //$NON-NLS-1$
		try (OutputStream out = Files.newOutputStream(complete); ZipOutputStream zip = new ZipOutputStream(out)) {
			for (final String entry : WELL_FORMED) {
				zip.putNextEntry(new ZipEntry(entry));
				if (!entry.endsWith("/")) { //$NON-NLS-1$
					zip.write(MANIFEST.getBytes(StandardCharsets.UTF_8));
				}
				zip.closeEntry();
			}
			zip.putNextEntry(new ZipEntry(LIBRARY + "/new.txt")); //$NON-NLS-1$
			final byte[] data = new byte[256 * 1024];
			new Random(1).nextBytes(data);
			zip.write(data);
			zip.closeEntry();
		}
		final byte[] bytes = Files.readAllBytes(complete);
		final Path archive = tempDir.resolve("truncated.zip"); //$NON-NLS-1$
		Files.write(archive, Arrays.copyOf(bytes, bytes.length / 2));

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		final Path library = getLibraryFolder().resolve(LIBRARY);
		assertTrue(Arrays.equals(before, Files.readAllBytes(library.resolve("old.txt"))), //$NON-NLS-1$
				"the installed library must stay as it was"); //$NON-NLS-1$
		assertFalse(Files.exists(library.resolve("new.txt"))); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("bytesOfTheLastLocalHeader")
	void keepsTheInstalledLibraryWhenTheArchiveIsCut(final int length) throws Exception {
		final Path library = installLibraryWithOldFile();
		// the archive ends in the local header of its last entry or in its name
		final byte[] update = Files.readAllBytes(createUpdate());
		final byte[] cut = Arrays.copyOf(update, lastLocalHeader(update) + length);

		assertUpdateRejected(library, Files.write(tempDir.resolve("cut.zip"), cut)); //$NON-NLS-1$
	}

	/** The local header has 30 bytes, the name of the entry follows it. */
	static Stream<Integer> bytesOfTheLastLocalHeader() {
		return IntStream.of(0, 1, 4, 10, 29, 30, 40).boxed();
	}

	@Test
	void keepsTheInstalledLibraryWhenALocalHeaderIsDamaged() throws Exception {
		final Path library = installLibraryWithOldFile();
		// the central directory is complete, but the entries end at the damaged header
		final byte[] update = Files.readAllBytes(createUpdate());
		update[lastLocalHeader(update)] = 0;

		assertUpdateRejected(library, Files.write(tempDir.resolve("damaged.zip"), update)); //$NON-NLS-1$
	}

	@Test
	void keepsTheInstalledLibraryWhenALocalHeaderRepeatsAnotherName() throws Exception {
		final Path library = installLibraryWithOldFile();
		// the central directory lists the folders a and b, the local headers a twice
		final String first = LIBRARY + "/a/"; //$NON-NLS-1$
		final List<String> update = new ArrayList<>(WELL_FORMED);
		update.addAll(List.of(first, LIBRARY + "/b/")); //$NON-NLS-1$
		final byte[] archive = Files.readAllBytes(createArchive("repeated.zip", update, //$NON-NLS-1$
				manifest("Library", product("extracttest", versionInfo("2.0.0"))))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final byte[] name = first.getBytes(StandardCharsets.UTF_8);
		System.arraycopy(name, 0, archive, lastLocalHeader(archive) + 30, name.length);

		assertUpdateRejected(library, Files.write(tempDir.resolve("patched.zip"), archive)); //$NON-NLS-1$
	}

	@Test
	void replacesTheInstalledLibraryOnUpdate() throws Exception {
		final Path library = installLibraryWithOldFile();

		LibraryManager.INSTANCE.extractLibrary(createUpdate(), null, false, false);

		assertTrue(Files.isRegularFile(library.resolve("new.txt"))); //$NON-NLS-1$
		assertFalse(Files.exists(library.resolve("old.txt")), "the previous version must be replaced, not merged"); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(new Version(1, 0, 0)), LibraryTestFixtures.getExtractedVersions("extracttest"), //$NON-NLS-1$
				"the library must be listed once"); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@Test
	void doesNotReplaceTheFolderOfAnotherLibrary() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path archive = createArchive("another-library.zip", WELL_FORMED, //$NON-NLS-1$
				manifest("Library", product("anothertest", versionInfo("1.0.0")))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final IOException exception = assertRejectedAsReplacement(library, archive);

		assertEquals(MessageFormat.format(Messages.LibraryManager_ArchiveReplacesLibrary, "extracttest", //$NON-NLS-1$
				new Version(1, 0, 0), Path.of(LIBRARY), "anothertest", new Version(1, 0, 0)), //$NON-NLS-1$
				exception.getMessage());
	}

	@Test
	void doesNotReplaceTheFolderOfAnotherVersion() throws Exception {
		final Path library = installLibraryWithOldFile();
		// the folder is named for version 1.0.0, the manifest is that of version 2.0.0
		final Path archive = createArchive("another-version.zip", WELL_FORMED, //$NON-NLS-1$
				manifest("Library", product("extracttest", versionInfo("2.0.0")))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final IOException exception = assertRejectedAsReplacement(library, archive);

		assertEquals(MessageFormat.format(Messages.LibraryManager_ArchiveReplacesLibrary, "extracttest", //$NON-NLS-1$
				new Version(1, 0, 0), Path.of(LIBRARY), "extracttest", new Version(2, 0, 0)), //$NON-NLS-1$
				exception.getMessage());
	}

	@Test
	void replacesAFolderWithoutAnInstalledLibrary() throws Exception {
		// a folder that is no installed library, for example without a manifest, is
		// replaced as before
		final Path folder = Files.createDirectories(getLibraryFolder().resolve(LIBRARY));
		Files.writeString(folder.resolve("leftover.txt"), "leftover"); //$NON-NLS-1$ //$NON-NLS-2$

		LibraryManager.INSTANCE.extractLibrary(createUpdate(), null, false, false);

		assertTrue(Files.isRegularFile(folder.resolve("new.txt"))); //$NON-NLS-1$
		assertFalse(Files.exists(folder.resolve("leftover.txt"))); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@Test
	void replacesTheFolderOfAnInstalledLibraryThatWasDeleted() throws Exception {
		final Path library = installLibraryWithOldFile();
		// removed by hand: the library can still be listed
		deleteTree(library);
		final Path archive = createArchive("after-deletion.zip", WELL_FORMED, //$NON-NLS-1$
				manifest("Library", product("extracttest", versionInfo("2.0.0")))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		LibraryManager.INSTANCE.extractLibrary(archive, null, false, false);

		assertTrue(Files.isRegularFile(library.resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@Test
	void keepsTheInstalledLibraryListedWhenTheSwapFails() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Map<String, String> before = contentOf(library);
		final Path archive = createUpdate();
		final Object installer = newInstaller(getLibraryFolder(), (source, target) -> {
			if (source.getParent().getFileName().toString().startsWith("extract-")) { //$NON-NLS-1$
				throw new IOException(MOVE_FAILURE); // the staged library cannot be put in place
			}
			Files.move(source, target);
		});
		// only a failed swap shows the map unchanged; JDK 26+ warns here (JEP 500)
		final Field field = LibraryManager.class.getDeclaredField("archiveInstaller"); //$NON-NLS-1$
		field.setAccessible(true);
		final Object original = field.get(LibraryManager.INSTANCE);
		field.set(LibraryManager.INSTANCE, installer);
		try {
			assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));
		} finally {
			field.set(LibraryManager.INSTANCE, original);
		}

		assertEquals(before, contentOf(library), "the installed library must be restored"); //$NON-NLS-1$
		assertEquals(List.of(new Version(1, 0, 0)), LibraryTestFixtures.getExtractedVersions("extracttest"), //$NON-NLS-1$
				"the library map must list the installed library"); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@ParameterizedTest(name = "\"{0}\"")
	@MethodSource("folderNamesWithTrailingDotOrSpace")
	void rejectsAFolderNameWithATrailingDotOrSpace(final String folder) throws Exception {
		assertUpdateRejected(installLibraryWithOldFile(), folder);
	}

	/**
	 * Windows drops a trailing dot or space, so these names would be the installed
	 * library or the staging folder there.
	 */
	static Stream<String> folderNamesWithTrailingDotOrSpace() {
		return Stream.of(LIBRARY + ".", LIBRARY + " ", ".staging.", ".staging "); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	void rejectsAFolderNameThatDiffersFromTheInstalledFolderOnlyInCase() throws Exception {
		final Path library = installLibraryWithOldFile();
		final String folder = LIBRARY.toUpperCase(Locale.ROOT);
		// another name of the installed folder only where case is ignored (Windows)
		assumeTrue(Files.isDirectory(getLibraryFolder().resolve(folder)), "the file system is case-sensitive"); //$NON-NLS-1$

		assertUpdateRejected(library, folder);
	}

	@Test
	void rejectsAnArchiveWithoutLibraryFolder() throws Exception {
		final Path archive = createArchive("flat.zip", List.of("./", "LICENSE")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isDirectory(getLibraryFolder().resolve(UNRELATED)));
	}

	@Test
	void keepsTheInstalledLibraryWhenTheManifestIsMissing() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Map<String, String> before = contentOf(library);
		final Path archive = createArchive("no-manifest.zip", //$NON-NLS-1$
				List.of(LIBRARY + "/", LIBRARY + "/typelib/", LIBRARY + "/new.txt")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
		assertInstalledLibraryListed();
		assertNoStagingLeft();
	}

	@Test
	void keepsTheInstalledLibraryWhenTheTypelibFolderIsMissing() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Map<String, String> before = contentOf(library);
		// a valid manifest, but a library without typelib folder cannot be imported
		// into a project
		final Path missing = createArchive("no-typelib.zip", //$NON-NLS-1$
				List.of(LIBRARY + "/", LIBRARY + "/MANIFEST.MF", LIBRARY + "/new.txt")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final Path file = createArchive("typelib-file.zip", //$NON-NLS-1$
				List.of(LIBRARY + "/", LIBRARY + "/MANIFEST.MF", LIBRARY + "/typelib", LIBRARY + "/new.txt")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

		for (final Path archive : List.of(missing, file)) {
			assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false),
					archive.getFileName().toString());

			assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
			assertInstalledLibraryListed();
			assertNoStagingLeft();
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidManifests")
	void keepsTheInstalledLibraryWhenTheManifestIsInvalid(final String description, final String manifest)
			throws Exception {
		final Path library = installLibraryWithOldFile();
		final Map<String, String> before = contentOf(library);
		final List<String> update = new ArrayList<>(WELL_FORMED);
		update.add(LIBRARY + "/new.txt"); //$NON-NLS-1$
		final Path archive = createArchive("invalid-manifest.zip", update, manifest); //$NON-NLS-1$

		assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false),
				description);

		assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
		assertInstalledLibraryListed();
		assertNoStagingLeft();
	}

	/**
	 * Manifests that do not describe a library that can be listed, named by what is
	 * wrong with them.
	 */
	static Stream<Arguments> invalidManifests() {
		return Stream.of(
				Arguments.of("not a library", manifest("Project", product("extracttest", versionInfo("2.0.0")))), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				Arguments.of("no product", manifest("Library", "")), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				Arguments.of("no symbolic name", //$NON-NLS-1$
						manifest("Library", "<Product Name=\"Extract Test\">" + versionInfo("2.0.0") + "</Product>")), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				Arguments.of("no version info", manifest("Library", product("extracttest", ""))), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				Arguments.of("no version", manifest("Library", //$NON-NLS-1$ //$NON-NLS-2$
						product("extracttest", "<VersionInfo Author=\"test\" Date=\"2026-11-30\"/>"))), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("version that is no OSGi version", //$NON-NLS-1$
						manifest("Library", product("extracttest", versionInfo("1.0.0-SNAPSHOT")))), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				Arguments.of("broken XML", XML_DECLARATION + "<Manifest Scope=\"Library\"><Product"), //$NON-NLS-1$ //$NON-NLS-2$
				Arguments.of("empty file", "")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void restoresTheInstalledLibraryWhenTheSwapFails() throws Throwable {
		final Swap swap = createSwap();
		final Object installer = newInstaller(swap.store(), (source, target) -> {
			if (source.equals(swap.staged())) {
				throw new IOException(MOVE_FAILURE);
			}
			Files.move(source, target);
		});

		final IOException e = assertThrows(IOException.class,
				() -> replaceFolder(installer, swap.staged(), swap.installed()));

		assertEquals(MOVE_FAILURE, e.getMessage());
		assertEquals(swap.before(), contentOf(swap.installed()), "the backup must be restored"); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(swap.staged().resolve("new.txt")), "the staged library is left to its owner"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNoBackupLeft(swap.store());
	}

	@Test
	void restoresTheInstalledLibraryWhenAFileCannotBeDeleted() throws Throwable {
		final Swap swap = createSwap();
		final Object installer = newInstaller(swap.store(), Files::move);
		final IOException e;
		if (File.separatorChar == '\\') {
			// Windows does not delete a file that is open without FILE_SHARE_DELETE
			try (InputStream in = new FileInputStream(swap.installed().resolve("old.txt").toFile())) { //$NON-NLS-1$
				e = assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			}
		} else {
			// elsewhere a folder without write permission keeps its files
			assumeTrue(swap.installed().toFile().setWritable(false), "the permission cannot be changed"); //$NON-NLS-1$
			assumeFalse(Files.isWritable(swap.installed()), "the permission is not enforced, for example for root"); //$NON-NLS-1$
			try {
				e = assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			} finally {
				swap.installed().toFile().setWritable(true);
			}
		}

		assertTrue(e.getSuppressed().length == 0, "the library must be restored"); //$NON-NLS-1$
		assertEquals(swap.before(), contentOf(swap.installed()), "the deleted files must be restored"); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(swap.staged().resolve("new.txt")), "the staged library is left to its owner"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNoBackupLeft(swap.store());
	}

	@Test
	void keepsTheReadOnlyFilesWhenAFileCannotBeDeleted() throws Throwable {
		final Swap swap = createSwap();
		try (Stream<Path> files = Files.walk(swap.installed())) {
			for (final Path file : files.filter(Files::isRegularFile).toList()) {
				LibraryPermission.setPathReadOnly(file);
			}
		}
		final Path old = swap.installed().resolve("old.txt"); //$NON-NLS-1$
		final Path manifest = swap.installed().resolve(LibraryManager.MANIFEST);
		assumeFalse(Files.isWritable(old), "the read-only attribute is not enforced, for example for root"); //$NON-NLS-1$
		final Object installer = newInstaller(swap.store(), Files::move);
		final IOException e;
		if (File.separatorChar == '\\') {
			// Windows does not delete a file that is open without FILE_SHARE_DELETE
			try (InputStream in = new FileInputStream(old.toFile())) {
				e = assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			}
		} else {
			// elsewhere a folder without write permission keeps its files
			assumeTrue(swap.installed().toFile().setWritable(false), "the permission cannot be changed"); //$NON-NLS-1$
			assumeFalse(Files.isWritable(swap.installed()), "the permission is not enforced, for example for root"); //$NON-NLS-1$
			try {
				e = assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			} finally {
				swap.installed().toFile().setWritable(true);
			}
		}

		assertTrue(e.getSuppressed().length == 0, "the library must be restored"); //$NON-NLS-1$
		assertEquals(swap.before(), contentOf(swap.installed()), "the deleted files must be restored"); //$NON-NLS-1$
		assertFalse(Files.isWritable(old), "the file that was not deleted must stay read-only"); //$NON-NLS-1$
		assertFalse(Files.isWritable(manifest), "the restored file must be read-only"); //$NON-NLS-1$
		assertNoBackupLeft(swap.store());
	}

	@Test
	void keepsTheBackupWhenItCannotBeRestored() throws Throwable {
		final Swap swap = createSwap();
		final Object installer = newInstaller(swap.store(), (from, to) -> {
			if (to.equals(swap.installed())) {
				// neither the staged library nor the backup can be put in place
				throw new IOException(MOVE_FAILURE);
			}
			Files.move(from, to);
		});

		final IOException e = assertThrows(IOException.class,
				() -> replaceFolder(installer, swap.staged(), swap.installed()));

		assertEquals(MOVE_FAILURE, e.getMessage());
		assertEquals(1, e.getSuppressed().length, "the failed restore must be reported"); //$NON-NLS-1$
		assertFalse(Files.exists(swap.installed()));
		assertEquals(swap.before(), contentOf(getBackup(swap.store())), "the backup must keep the previous library"); //$NON-NLS-1$
	}

	@Test
	void keepsTheBackupWhenThePermissionsCannotBeRestored() throws Throwable {
		final Swap swap = createSwap();
		try (Stream<Path> files = Files.walk(swap.installed())) {
			for (final Path file : files.filter(Files::isRegularFile).toList()) {
				LibraryPermission.setPathReadOnly(file);
			}
		}
		assumeFalse(Files.isWritable(swap.installed().resolve("old.txt")), //$NON-NLS-1$
				"the read-only attribute is not enforced, for example for root"); //$NON-NLS-1$
		// the same failure with the permissions restored, which deletes the backup
		final IOException expected = replaceWithAFileThatCannotBeDeleted(newInstaller(swap.store(), Files::move), swap);
		assertNoBackupLeft(swap.store());
		final List<String> store = folderNames(swap.store());
		final IOException permissionFailure = new IOException(PERMISSION_FAILURE);
		final Object installer = newInstaller(swap.store(), Files::move, (source, target) -> {
			throw permissionFailure;
		});

		final IOException e = replaceWithAFileThatCannotBeDeleted(installer, swap);

		assertEquals(expected.getClass(), e.getClass(), "the original failure must be thrown"); //$NON-NLS-1$
		assertEquals(expected.getMessage(), e.getMessage(), "the original failure must be thrown"); //$NON-NLS-1$
		assertEquals(1, e.getSuppressed().length, "the failed restore of the permissions must be reported"); //$NON-NLS-1$
		assertTrue(Arrays.asList(e.getSuppressed()[0].getSuppressed()).contains(permissionFailure),
				"the failed restore of the permissions must be reported"); //$NON-NLS-1$
		assertEquals(swap.before(), contentOf(swap.installed()), "the deleted files must be restored"); //$NON-NLS-1$
		assertEquals(swap.before(), contentOf(getBackup(swap.store())), "the backup must keep the previous library"); //$NON-NLS-1$
		assertFalse(Files.isWritable(getBackup(swap.store()).resolve("old.txt")), //$NON-NLS-1$
				"the backup must keep the permissions"); //$NON-NLS-1$
		assertEquals(store, folderNames(swap.store()), "no folder may be added to the library store"); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(swap.staged().resolve("new.txt")), "the staged library is left to its owner"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * Replace the installed library while one of its files cannot be deleted.
	 *
	 * @return the failure of the replacement
	 */
	private static IOException replaceWithAFileThatCannotBeDeleted(final Object installer, final Swap swap)
			throws IOException {
		if (File.separatorChar == '\\') {
			// Windows does not delete a file that is open without FILE_SHARE_DELETE
			try (InputStream in = new FileInputStream(swap.installed().resolve("old.txt").toFile())) { //$NON-NLS-1$
				return assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			}
		}
		// elsewhere a folder without write permission keeps its files
		assumeTrue(swap.installed().toFile().setWritable(false), "the permission cannot be changed"); //$NON-NLS-1$
		assumeFalse(Files.isWritable(swap.installed()), "the permission is not enforced, for example for root"); //$NON-NLS-1$
		try {
			return assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
		} finally {
			swap.installed().toFile().setWritable(true);
		}
	}

	@Test
	void keepsTheBackupWhenAnotherFolderTakesThePlaceOfTheLibrary() throws Throwable {
		final Swap swap = createSwap();
		final Path other = createLibraryFolder(tempDir.resolve("other"), "other.txt"); //$NON-NLS-1$ //$NON-NLS-2$
		final Map<String, String> expected = contentOf(other);
		final Object installer = newInstaller(swap.store(), (source, target) -> {
			if (source.equals(swap.staged())) {
				// another process creates the folder after the installed one was deleted
				Files.move(other, target);
				throw new IOException(MOVE_FAILURE);
			}
			Files.move(source, target);
		});

		final IOException e = assertThrows(IOException.class,
				() -> replaceFolder(installer, swap.staged(), swap.installed()));

		assertEquals(MOVE_FAILURE, e.getMessage());
		assertEquals(1, e.getSuppressed().length, "the failed restore must be reported"); //$NON-NLS-1$
		assertEquals(expected, contentOf(swap.installed()), "the other folder must not be changed"); //$NON-NLS-1$
		assertEquals(swap.before(), contentOf(getBackup(swap.store())), "the backup must keep the previous library"); //$NON-NLS-1$
	}

	@Test
	void completesTheRestOfTheInstalledLibrary() throws Throwable {
		final Swap swap = createSwap();
		final Path kept = Files.createDirectories(swap.installed().resolve("typelib")).resolve("kept.txt"); //$NON-NLS-1$ //$NON-NLS-2$
		Files.writeString(kept, "kept"); //$NON-NLS-1$
		final Map<String, String> before = contentOf(swap.installed());
		// the rest of the installed library is completed from the backup, not moved
		final Object installer = newInstaller(swap.store(), (source, target) -> {
			throw new IOException(MOVE_FAILURE);
		});
		final IOException e;
		if (File.separatorChar == '\\') {
			try (InputStream in = new FileInputStream(kept.toFile())) {
				e = assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			}
		} else {
			assumeTrue(kept.getParent().toFile().setWritable(false), "the permission cannot be changed"); //$NON-NLS-1$
			assumeFalse(Files.isWritable(kept.getParent()), "the permission is not enforced, for example for root"); //$NON-NLS-1$
			try {
				e = assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
			} finally {
				kept.getParent().toFile().setWritable(true);
			}
		}

		assertFalse(MOVE_FAILURE.equals(e.getMessage()), "the installed folder must not be replaced"); //$NON-NLS-1$
		assertTrue(e.getSuppressed().length == 0, "the library must be restored"); //$NON-NLS-1$
		assertEquals(before, contentOf(swap.installed()), "the deleted files must be restored"); //$NON-NLS-1$
		assertNoBackupLeft(swap.store());
	}

	@Test
	void keepsTheInstalledLibraryWhenItCannotBeCopied() throws Throwable {
		final Swap swap = createSwap();
		final Object installer = newInstaller(swap.store(), Files::move);
		final Path unreadable = swap.installed().resolve("old.txt"); //$NON-NLS-1$
		final Map<String, String> expected = new TreeMap<>(swap.before());
		if (File.separatorChar == '\\') {
			// a junction is not copied
			createJunction(swap.installed().resolve("junction"), Files.createDirectories(tempDir.resolve("outside"))); //$NON-NLS-1$ //$NON-NLS-2$
			expected.put("junction", "<folder>"); //$NON-NLS-1$ //$NON-NLS-2$
		} else {
			assumeTrue(unreadable.toFile().setReadable(false), "the permission cannot be changed"); //$NON-NLS-1$
			assumeFalse(Files.isReadable(unreadable), "the permission is not enforced, for example for root"); //$NON-NLS-1$
		}
		try {
			assertThrows(IOException.class, () -> replaceFolder(installer, swap.staged(), swap.installed()));
		} finally {
			unreadable.toFile().setReadable(true);
		}

		assertEquals(expected, contentOf(swap.installed()), "the installed library must not be changed"); //$NON-NLS-1$
		assertTrue(Files.isRegularFile(swap.staged().resolve("new.txt")), "the staged library is left to its owner"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNoBackupLeft(swap.store());
	}

	@Test
	void keepsTheFilesBehindAJunctionWhenTheLibraryIsUpdated() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path sentinel = Files.createDirectories(tempDir.resolve("outside")).resolve("sentinel.txt"); //$NON-NLS-1$ //$NON-NLS-2$
		Files.writeString(sentinel, "sentinel"); //$NON-NLS-1$
		final Path junction = library.resolve("junction"); //$NON-NLS-1$
		createJunction(junction, sentinel.getParent());
		try {
			final Map<String, List<String>> listed = listedLibraries();
			final Map<String, String> before = contentOf(library);
			final Path archive = createUpdate();

			assertThrows(IOException.class, () -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

			assertEquals("sentinel", Files.readString(sentinel), "a file behind a junction must not be changed"); //$NON-NLS-1$ //$NON-NLS-2$
			assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
			assertEquals(listed, listedLibraries(), "the library map must stay as it was"); //$NON-NLS-1$
			assertNoStagingLeft();
		} finally {
			Files.deleteIfExists(junction);
		}
	}

	@Test
	void deletesAJunctionWithoutItsTarget() throws Throwable {
		final Path folder = Files.createDirectories(tempDir.resolve("folder")); //$NON-NLS-1$
		final Path sentinel = Files.createDirectories(tempDir.resolve("outside")).resolve("sentinel.txt"); //$NON-NLS-1$ //$NON-NLS-2$
		Files.writeString(sentinel, "sentinel"); //$NON-NLS-1$
		createJunction(folder.resolve("junction"), sentinel.getParent()); //$NON-NLS-1$
		final Method delete = Class.forName(INSTALLER, false, LibraryManager.class.getClassLoader())
				.getDeclaredMethod("deleteQuietly", Path.class); //$NON-NLS-1$
		delete.setAccessible(true);

		delete.invoke(null, folder);

		assertFalse(Files.exists(folder), "the folder must be deleted"); //$NON-NLS-1$
		assertEquals("sentinel", Files.readString(sentinel), "a file behind a junction must not be deleted"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void refusesAnArchiveAboveTheEntryLimit() throws Exception {
		final Path library = installLibraryWithOldFile();

		assertUpdateRejected(library, createArchive("many.zip", entries(MAX_ENTRIES + 1))); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@Test
	void refusesAnArchiveAboveTheExtractedSizeLimit() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path archive = createUpdate();

		withExtractedBytesLimit(contentBytes(archive) - 1, () -> {
			final String message = assertUpdateRejected(library, archive).getMessage();
			assertTrue(message.contains(MAX_EXTRACTED_BYTES), message);
		});
		assertNoStagingLeft();
	}

	/** such an entry is read to its end, although its content is not written */
	@ParameterizedTest
	@ValueSource(strings = { "__MACOSX/._" + LIBRARY, "readme.txt", LIBRARY + "/doc/" }) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	void countsTheContentOfEntriesThatIsNotWritten(final String entry) throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path archive = createUpdate();
		addEntryWithContent(archive, entry);

		withExtractedBytesLimit(contentBytes(archive) - 1, () -> assertUpdateRejected(library, archive));
		withExtractedBytesLimit(contentBytes(archive),
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isRegularFile(library.resolve("new.txt")), "the update must be installed"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNoStagingLeft();
	}

	@Test
	void leavesTheInstalledFolderUnchangedWhenALimitIsExceeded() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Map<String, String> before = contentOf(library);
		final Path archive = createUpdate();

		withExtractedBytesLimit(contentBytes(archive) - 1, () -> assertThrows(IOException.class,
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false)));

		assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
		assertEquals(List.of(new Version(1, 0, 0)), LibraryTestFixtures.getExtractedVersions("extracttest"), //$NON-NLS-1$
				"the library map must list the installed library"); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@Test
	void refusesAnArchiveAboveTheConfiguredEntryLimit() throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path archive = createUpdate();

		withLimit(MAX_EXTRACTED_ENTRIES, Integer.toString(entryCount(archive) - 1), () -> {
			final String message = assertUpdateRejected(library, archive).getMessage();
			assertTrue(message.contains(MAX_EXTRACTED_ENTRIES), message);
		});
		assertNoStagingLeft();
	}

	@Test
	void installsAnArchiveAtTheConfiguredEntryLimit() throws Exception {
		final Path archive = createArchive("within.zip", WELL_FORMED); //$NON-NLS-1$

		withLimit(MAX_EXTRACTED_ENTRIES, Integer.toString(entryCount(archive)),
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	@ParameterizedTest
	@ValueSource(strings = { "invalid", "0", "-1" }) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	void usesTheDefaultLimitsForInvalidValues(final String value) throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path archive = createUpdate();

		withLimit(MAX_EXTRACTED_ENTRIES, value, () -> withLimit(MAX_EXTRACTED_BYTES, value,
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false)));

		assertTrue(Files.isRegularFile(library.resolve("new.txt")), "the update must be installed"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNoStagingLeft();
	}

	@ParameterizedTest
	@ValueSource(strings = { "invalid", "0", "-1" }) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	void keepsTheDefaultEntryLimitForInvalidValues(final String value) throws Exception {
		final Path library = installLibraryWithOldFile();
		final Path archive = createArchive("many.zip", entries(MAX_ENTRIES + 1)); //$NON-NLS-1$

		withLimit(MAX_EXTRACTED_ENTRIES, value, () -> assertUpdateRejected(library, archive));
		assertNoStagingLeft();
	}

	@Test
	void installsAnArchiveWithinTheLimits() throws Exception {
		// exactly at the limit of the content: the limit of the entries is not tried
		// here, as it takes long to extract so many entries
		final Path archive = createArchive("within.zip", WELL_FORMED); //$NON-NLS-1$

		withExtractedBytesLimit(contentBytes(archive),
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertTrue(Files.isRegularFile(getLibraryFolder().resolve(LIBRARY).resolve("MANIFEST.MF"))); //$NON-NLS-1$
		assertNoStagingLeft();
	}

	/** Create a junction, which exists on Windows only and needs no privilege. */
	private static void createJunction(final Path link, final Path target) throws IOException, InterruptedException {
		assumeTrue(File.separatorChar == '\\', "junctions exist on Windows only"); //$NON-NLS-1$
		final Process process = new ProcessBuilder("cmd", "/c", "mklink", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				"/J", link.toString(), target.toString()).redirectErrorStream(true).start(); //$NON-NLS-1$
		process.getInputStream().readAllBytes();
		assumeTrue(process.waitFor() == 0, "the junction cannot be created"); //$NON-NLS-1$
	}

	private static void assertNoStagingLeft() throws IOException {
		final Path staging = getLibraryFolder().resolve(".staging"); //$NON-NLS-1$
		if (Files.isDirectory(staging)) {
			try (var content = Files.list(staging)) {
				assertTrue(content.findAny().isEmpty(), "the staging folder must be empty"); //$NON-NLS-1$
			}
		}
	}

	/**
	 * Extract an update of the installed library in {@code folder}, which must be
	 * rejected without a change of the library store or the library map.
	 */
	private void assertUpdateRejected(final Path library, final String folder) throws IOException {
		assertUpdateRejected(library, createArchive("rejected.zip", //$NON-NLS-1$
				List.of(folder + "/", folder + "/MANIFEST.MF", folder + "/typelib/", folder + "/new.txt"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
				manifest("Library", product("extracttest", versionInfo("2.0.0"))))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/**
	 * Extract {@code archive}, which must be rejected because its folder holds
	 * another installed library or version, without a change of the library store
	 * or the library map.
	 */
	private static IOException assertRejectedAsReplacement(final Path library, final Path archive) throws IOException {
		final Map<String, String> before = contentOf(library);
		final Map<String, List<String>> listed = listedLibraries();
		final List<String> store = folderNames(getLibraryFolder());

		final IOException exception = assertThrows(IOException.class,
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
		assertEquals(listed, listedLibraries(), "the library map must stay as it was"); //$NON-NLS-1$
		assertEquals(store, folderNames(getLibraryFolder()), "no folder may be added to the library store"); //$NON-NLS-1$
		assertNoStagingLeft();
		return exception;
	}

	/**
	 * Extract {@code archive}, which must be rejected without a change of the
	 * library store or the library map.
	 */
	private static IOException assertUpdateRejected(final Path library, final Path archive) throws IOException {
		final Map<String, String> before = contentOf(library);
		final Map<String, List<String>> listed = listedLibraries();
		final List<String> store = folderNames(getLibraryFolder());

		final IOException exception = assertThrows(IOException.class,
				() -> LibraryManager.INSTANCE.extractLibrary(archive, null, false, false));

		assertEquals(before, contentOf(library), "the installed library must stay as it was"); //$NON-NLS-1$
		assertEquals(listed, listedLibraries(), "the library map must stay as it was"); //$NON-NLS-1$
		assertEquals(store, folderNames(getLibraryFolder()), "no folder may be added to the library store"); //$NON-NLS-1$
		assertNoStagingLeft();
		return exception;
	}

	/** The listed libraries with the version and the folder of each record. */
	private static Map<String, List<String>> listedLibraries() {
		final Map<String, List<String>> listed = new TreeMap<>();
		LibraryManager.INSTANCE.getExtractedLibraries().forEach((name, records) -> listed.put(name,
				records.stream().map(r -> r.version() + "@" + r.path().getFileName()).sorted().toList())); //$NON-NLS-1$
		return listed;
	}

	private static List<String> folderNames(final Path folder) throws IOException {
		try (var content = Files.list(folder)) {
			return content.map(path -> path.getFileName().toString()).sorted().toList();
		}
	}

	private static Path getLibraryFolder() {
		return ResourcesPlugin.getWorkspace().getRoot().getRawLocation().toFile().toPath()
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY);
	}

	private Path createArchive(final String name, final List<String> entries) throws IOException {
		return createArchive(name, entries, MANIFEST);
	}

	/**
	 * Create an archive with the given entries, every file with the given content.
	 */
	private Path createArchive(final String name, final List<String> entries, final String content) throws IOException {
		final Path archive = tempDir.resolve(name);
		try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(archive));
				ZipOutputStream zip = new ZipOutputStream(out)) {
			for (final String entry : entries) {
				zip.putNextEntry(new ZipEntry(entry));
				if (!entry.endsWith("/") && !entry.endsWith("\\")) { //$NON-NLS-1$ //$NON-NLS-2$
					zip.write(content.getBytes(StandardCharsets.UTF_8));
				}
				zip.closeEntry();
			}
		}
		return archive;
	}

	/** A manifest with the given scope and content, for example a product. */
	private static String manifest(final String scope, final String content) {
		return XML_DECLARATION + "<Manifest Scope=\"" + scope + "\">" + content + "</Manifest>\n"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/** A product of the library with the given symbolic name and content. */
	private static String product(final String symbolicName, final String content) {
		return "<Product Name=\"Extract Test\" SymbolicName=\"" + symbolicName + "\">" + content + "</Product>"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/** The version info of a product with the given version. */
	private static String versionInfo(final String version) {
		return "<VersionInfo Version=\"" + version + "\" Author=\"test\" Date=\"2026-11-23\"/>"; //$NON-NLS-1$ //$NON-NLS-2$
	}

	private Path installLibraryWithOldFile() throws IOException {
		final List<String> installed = new ArrayList<>(WELL_FORMED);
		installed.add(LIBRARY + "/old.txt"); //$NON-NLS-1$
		LibraryManager.INSTANCE.extractLibrary(createArchive("installed.zip", installed), null, false, false); //$NON-NLS-1$
		return getLibraryFolder().resolve(LIBRARY);
	}

	/**
	 * A new archive of the installed library, in the same library folder, with
	 * another file. The folder of another library or version is not replaced.
	 */
	private Path createUpdate() throws IOException {
		final List<String> update = new ArrayList<>(WELL_FORMED);
		update.add(LIBRARY + "/new.txt"); //$NON-NLS-1$
		return createArchive("update.zip", update); //$NON-NLS-1$
	}

	/**
	 * The offset of the local header of the last entry, read from the central
	 * directory of an archive without comment (APPNOTE.TXT 4.3.12, 4.3.16).
	 */
	private static int lastLocalHeader(final byte[] archive) {
		final ByteBuffer zip = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
		final int end = archive.length - 22;
		int header = zip.getInt(end + 16);
		int last = 0;
		for (int i = zip.getShort(end + 10); i > 0; i--) {
			last = Math.max(last, zip.getInt(header + 42));
			header += 46 + zip.getShort(header + 28) + zip.getShort(header + 30) + zip.getShort(header + 32);
		}
		assertEquals(0x04034b50, zip.getInt(last), "no local header"); //$NON-NLS-1$
		return last;
	}

	private static void assertInstalledLibraryListed() {
		assertTrue(LibraryTestFixtures.getExtractedVersions("extracttest").contains(new Version(1, 0, 0)), //$NON-NLS-1$
				"the installed library must stay listed"); //$NON-NLS-1$
	}

	/**
	 * The files and folders below {@code folder}, with the content of the files.
	 */
	private static Map<String, String> contentOf(final Path folder) throws IOException {
		final Map<String, String> content = new TreeMap<>();
		try (var walk = Files.walk(folder)) {
			for (final Path path : walk.toList()) {
				content.put(folder.relativize(path).toString().replace('\\', '/'), Files.isDirectory(path) ? "<folder>" //$NON-NLS-1$
						: Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
			}
		}
		return content;
	}

	/** An installed and a staged library folder in a library store of its own. */
	private record Swap(Path store, Path installed, Path staged, Map<String, String> before) {
	}

	private Swap createSwap() throws IOException {
		final Path store = Files.createDirectories(tempDir.resolve("store")); //$NON-NLS-1$
		final Path installed = createLibraryFolder(store.resolve(LIBRARY), "old.txt"); //$NON-NLS-1$
		final Path staged = createLibraryFolder(store.resolve(".staging").resolve("extract-test").resolve(LIBRARY), //$NON-NLS-1$ //$NON-NLS-2$
				"new.txt"); //$NON-NLS-1$
		return new Swap(store, installed, staged, contentOf(installed));
	}

	private static Path createLibraryFolder(final Path folder, final String file) throws IOException {
		Files.createDirectories(folder);
		Files.writeString(folder.resolve(LibraryManager.MANIFEST), MANIFEST);
		Files.writeString(folder.resolve(file), file);
		return folder;
	}

	private static void assertNoBackupLeft(final Path store) throws IOException {
		try (var content = Files.list(store.resolve(".staging"))) { //$NON-NLS-1$
			assertTrue(content.noneMatch(path -> path.getFileName().toString().startsWith("backup-")), //$NON-NLS-1$
					"the backup must be deleted"); //$NON-NLS-1$
		}
	}

	/**
	 * The backup of the installed library in the staging folder of {@code store}.
	 */
	private static Path getBackup(final Path store) throws IOException {
		try (var content = Files.list(store.resolve(".staging"))) { //$NON-NLS-1$
			final List<Path> backups = content.filter(path -> path.getFileName().toString().startsWith("backup-")) //$NON-NLS-1$
					.toList();
			assertEquals(1, backups.size(), "the backup must be kept"); //$NON-NLS-1$
			return backups.get(0).resolve(LIBRARY);
		}
	}

	/** The {@code FolderMover} of the installer, which is not visible here. */
	@FunctionalInterface
	private interface Mover {
		void move(Path source, Path target) throws IOException;
	}

	/**
	 * Create an installer of library archives that moves the folders with
	 * {@code mover}.
	 */
	private static Object newInstaller(final Path store, final Mover mover) throws ReflectiveOperationException {
		final ClassLoader loader = LibraryManager.class.getClassLoader();
		final Class<?> installerClass = Class.forName(INSTALLER, false, loader);
		final Class<?> moverClass = Class.forName(INSTALLER + "$FolderMover", false, loader); //$NON-NLS-1$
		final Constructor<?> constructor = installerClass.getDeclaredConstructor(Path.class, moverClass);
		constructor.setAccessible(true);
		return constructor.newInstance(store, implement(moverClass, "move", mover)); //$NON-NLS-1$
	}

	/**
	 * Create an installer of library archives that moves the folders with
	 * {@code mover} and gives a restored file the permissions of its copy with
	 * {@code restorer}.
	 */
	private static Object newInstaller(final Path store, final Mover mover, final Mover restorer)
			throws ReflectiveOperationException {
		final ClassLoader loader = LibraryManager.class.getClassLoader();
		final Class<?> installerClass = Class.forName(INSTALLER, false, loader);
		final Class<?> moverClass = Class.forName(INSTALLER + "$FolderMover", false, loader); //$NON-NLS-1$
		final Class<?> restorerClass = Class.forName(INSTALLER + "$PermissionRestorer", false, loader); //$NON-NLS-1$
		final Constructor<?> constructor = installerClass.getDeclaredConstructor(Path.class, moverClass, restorerClass);
		constructor.setAccessible(true);
		return constructor.newInstance(store, implement(moverClass, "move", mover), //$NON-NLS-1$
				implement(restorerClass, "restore", restorer)); //$NON-NLS-1$
	}

	/**
	 * Implement an interface of the installer whose method {@code name} takes two
	 * paths with {@code call}.
	 */
	private static Object implement(final Class<?> type, final String name, final Mover call) {
		return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
			if (name.equals(method.getName())) {
				call.move((Path) args[0], (Path) args[1]);
				return null;
			}
			return switch (method.getName()) {
			case "hashCode" -> Integer.valueOf(System.identityHashCode(proxy)); //$NON-NLS-1$
			case "equals" -> Boolean.valueOf(proxy == args[0]); //$NON-NLS-1$
			default -> type.getSimpleName();
			};
		});
	}

	/** Call {@code replaceFolder} of the installer. */
	private static Object replaceFolder(final Object installer, final Path staged, final Path target) throws Throwable {
		final Method replace = installer.getClass().getDeclaredMethod("replaceFolder", Path.class, Path.class); //$NON-NLS-1$
		replace.setAccessible(true);
		try {
			return replace.invoke(installer, staged, target);
		} catch (final InvocationTargetException e) {
			throw e.getCause();
		}
	}

	private static void deleteTree(final Path root) throws IOException {
		if (!Files.exists(root)) {
			return;
		}
		try (var walk = Files.walk(root)) {
			for (final Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
				LibraryPermission.setPathEditable(p);
				Files.delete(p);
			}
		}
	}

	/**
	 * The entries of a well-formed library archive, filled up with folders to the
	 * given number of entries
	 */
	private static List<String> entries(final int count) {
		final List<String> entries = new ArrayList<>(WELL_FORMED);
		for (int i = entries.size(); i < count; i++) {
			entries.add(LIBRARY + "/folder" + i + "/"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return entries;
	}

	/** The uncompressed size of all entries of an archive */
	private static long contentBytes(final Path archive) throws IOException {
		try (ZipFile zip = new ZipFile(archive.toFile())) {
			return zip.stream().mapToLong(ZipEntry::getSize).sum();
		}
	}

	/** Add an entry with content, also if its name is the one of a folder. */
	private static void addEntryWithContent(final Path archive, final String name) throws IOException {
		final Path copy = archive.resolveSibling("copy.zip"); //$NON-NLS-1$
		try (ZipFile zip = new ZipFile(archive.toFile());
				ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(copy))) {
			for (final ZipEntry entry : Collections.list(zip.entries())) {
				out.putNextEntry(new ZipEntry(entry.getName()));
				zip.getInputStream(entry).transferTo(out);
			}
			out.putNextEntry(new ZipEntry(name));
			out.write(new byte[100]);
		}
		Files.move(copy, archive, StandardCopyOption.REPLACE_EXISTING);
	}

	/** The number of entries of an archive */
	private static int entryCount(final Path archive) throws IOException {
		try (ZipFile zip = new ZipFile(archive.toFile())) {
			return zip.size();
		}
	}

	/** Run something with another limit of the bytes extracted from an archive. */
	private static void withExtractedBytesLimit(final long limit, final ThrowingRunnable runnable) throws Exception {
		withLimit(MAX_EXTRACTED_BYTES, Long.toString(limit), runnable);
	}

	/** Run something with another value of a system property of a limit. */
	private static void withLimit(final String property, final String value, final ThrowingRunnable runnable)
			throws Exception {
		final String previous = System.getProperty(property);
		System.setProperty(property, value);
		try {
			runnable.run();
		} finally {
			if (previous == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previous);
			}
		}
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}
}
