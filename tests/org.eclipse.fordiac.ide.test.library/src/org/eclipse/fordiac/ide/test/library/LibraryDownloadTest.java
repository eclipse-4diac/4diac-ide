/*******************************************************************************
 * Copyright (c) 2026 Osoft e.U., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *   Andrii Kozhushko - tests for applying exactly the requested library versions
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.fordiac.ide.library.LibraryChange;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryMarkerFactory;
import org.eclipse.fordiac.ide.library.LibraryRecord;
import org.eclipse.fordiac.ide.library.download.DownloadResult;
import org.eclipse.fordiac.ide.library.download.LibraryPackageDownloaderProvider;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.preferences.LibraryPreferenceConstants;
import org.eclipse.fordiac.ide.library.provider.ILibraryProvider.LibraryDescriptor;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.systemmanagement.ProjectCreator;
import org.eclipse.fordiac.ide.systemmanagement.SystemManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Version;
import org.osgi.framework.VersionRange;

/**
 * Resolves library dependencies through the {@link MockDownloader} or an
 * endpoint of the {@link MockDownloaderProvider}. Only the archives a test
 * imports directly are extracted, so all dependencies have to be downloaded.
 *
 * <p>
 * The automatic build is disabled and the project is built explicitly, so that
 * downloads and markers are completed when the build returns.
 */
class LibraryDownloadTest {
	private static final String PROJECT = "librarydownloadtest"; //$NON-NLS-1$
	private static final String LIB_LOC = "WORKSPACE_LOC/.lib/"; //$NON-NLS-1$
	private static final String TEST01 = "test01"; //$NON-NLS-1$
	private static final String TEST02 = "test02"; //$NON-NLS-1$
	private static final String TEST02_ARCHIVE = "test02-1.1.0"; //$NON-NLS-1$
	private static final String TEST03 = "test03"; //$NON-NLS-1$
	private static final String TEST06 = "test06"; //$NON-NLS-1$
	// what the archive of the catalogue source requires, unlike the archive of the
	// MockDownloader
	private static final String CATALOGUE_DEPENDENCY = "test03"; //$NON-NLS-1$
	private static final String V1_0_0 = "1.0.0"; //$NON-NLS-1$
	private static final String V1_1_0 = "1.1.0"; //$NON-NLS-1$
	private static final String V1_5_0 = "1.5.0"; //$NON-NLS-1$
	private static final String MOCK_SOURCE = "Mock"; //$NON-NLS-1$
	private static final String TEST_STANDARD_LIBRARY = "teststdlib"; //$NON-NLS-1$

	private static boolean previousAutoBuilding = true;
	private static boolean previousMockDownloaderActive;

	private IProject project;

	@BeforeAll
	static void setupBeforeClass() throws Exception {
		previousAutoBuilding = LibraryTestFixtures.isAutoBuilding();
		previousMockDownloaderActive = LibraryTestFixtures.isMockDownloaderActive();
		LibraryTestFixtures.setAutoBuilding(false);
		LibraryTestFixtures.setMockDownloaderActive(true);
		LibraryTestFixtures.removeFixtureLibraries();
		final IProject proj = ProjectCreator
				.of(PROJECT, ResourcesPlugin.getWorkspace().getRoot().getLocation().append(PROJECT))
				.create(new NullProgressMonitor());
		assertNotNull(proj);
		proj.refreshLocal(IResource.DEPTH_INFINITE, null);
	}

	@AfterAll
	static void cleanupAfterClass() {
		// every step runs, even if an earlier one fails, and all failures are reported
		assertAll("restore the test state", //$NON-NLS-1$
				() -> LibraryTestFixtures.deleteProject(PROJECT), LibraryTestFixtures::removeFixtureLibraries,
				MockDownloader::cleanUp,
				() -> LibraryTestFixtures.setMockDownloaderActive(previousMockDownloaderActive),
				() -> LibraryTestFixtures.setAutoBuilding(previousAutoBuilding));

		assertEquals(Boolean.valueOf(previousMockDownloaderActive),
				Boolean.valueOf(LibraryTestFixtures.isMockDownloaderActive()));
		assertEquals(Boolean.valueOf(previousAutoBuilding), Boolean.valueOf(LibraryTestFixtures.isAutoBuilding()));
		assertFalse(LibraryTestFixtures.hasFixtureLibraries());
	}

	@BeforeEach
	void setupBeforeEach() {
		project = ResourcesPlugin.getWorkspace().getRoot().getProject(PROJECT);
	}

	@AfterEach
	void cleanupAfterEach() {
		assertAll("reset the test state", //$NON-NLS-1$
				MockDownloader::resetHooks, () -> LibraryTestFixtures.setMockDownloaderActive(true),
				() -> LibraryTestFixtures.resetProject(project), LibraryTestFixtures::removeFixtureLibraries,
				LibraryDownloadTest::resetArchiveFallback);
	}

	private static void resetArchiveFallback() throws Exception {
		final org.osgi.service.prefs.Preferences preferences = InstanceScope.INSTANCE
				.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
		preferences.remove(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST);
		preferences.flush();
		Files.deleteIfExists(sharedArchive(TEST02, new Version(V1_1_0)));
		LibraryTestFixtures.deleteCachedManifests(TEST02, new Version(V1_1_0));
	}

	@Test
	void downloadsHighestMatchingVersion() throws Exception {
		assertHighestMatchingVersionDownloaded();
	}

	@Test
	void downloadsWithoutFileSystemNotifications() throws Exception {
		final Field watchServiceField = LibraryManager.class.getDeclaredField("watchService"); //$NON-NLS-1$
		watchServiceField.setAccessible(true);
		final Object originalWatchService = watchServiceField.get(LibraryManager.INSTANCE);
		try {
			watchServiceField.set(LibraryManager.INSTANCE, null);
			assertHighestMatchingVersionDownloaded();
			// Replacing the same library must not duplicate its cached version.
			LibraryTestFixtures.extract(TEST01 + "-" + V1_5_0); //$NON-NLS-1$
			assertEquals(List.of(new Version(V1_5_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
		} finally {
			watchServiceField.set(LibraryManager.INSTANCE, originalWatchService);
		}
		assertEquals(List.of(new Version(V1_5_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
	}

	private void assertHighestMatchingVersionDownloaded() throws Exception {
		// test02 1.1.0 requires test01 [1.0.0-2.0.0)
		LibraryTestFixtures.extract(TEST02_ARCHIVE);
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST01).isEmpty(),
				"no test01 version may be extracted, otherwise the download is bypassed"); //$NON-NLS-1$

		assertTrue(LibraryManager.INSTANCE.importLibrary(project, URI.create(LIB_LOC + TEST02_ARCHIVE), true, false));
		buildProject();

		final Manifest manifest = ManifestHelper.getContainerManifest(project);
		LibraryAssert.assertDependencyLinked(project, manifest, TEST02, V1_1_0, 0,
				TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_5_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(List.of(new Version(V1_5_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
		final IMarker[] markers = findManifestMarkers();
		assertEquals(0, markers.length, () -> describe(markers));
	}

	@Test
	void downloadsTheRequestedVersion() {
		final URI uri = LibraryManager.INSTANCE.getLibraryURI(project, TEST01, new Version(V1_1_0),
				new NullProgressMonitor());

		assertNotNull(uri);
		assertEquals(URI.create(LIB_LOC + TEST01 + "-" + V1_1_0), uri); //$NON-NLS-1$
		assertEquals(List.of(new Version(V1_1_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
	}

	@Test
	void doesNotDownloadAnotherVersionThanTheRequestedOne() {
		// the source offers test01, but not 1.2.0: its newest version is not what was
		// requested
		final URI uri = LibraryManager.INSTANCE.getLibraryURI(project, TEST01, new Version(1, 2, 0),
				new NullProgressMonitor());

		assertNull(uri);
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST01).isEmpty(), "no other version is installed"); //$NON-NLS-1$
	}

	@Test
	void downloadsFromConfiguredEndpoint() throws Exception {
		// only the endpoint of the additional provider can serve the dependency
		LibraryTestFixtures.setMockDownloaderActive(false);
		LibraryTestFixtures.extract(TEST02_ARCHIVE);

		assertTrue(LibraryManager.INSTANCE.importLibrary(project, URI.create(LIB_LOC + TEST02_ARCHIVE), true, false));
		buildProject();

		LibraryAssert.assertLibraryLinked(project, TEST01, V1_5_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(List.of(new Version(V1_5_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
		final IMarker[] markers = findManifestMarkers();
		assertEquals(0, markers.length, () -> describe(markers));
	}

	@Test
	void reportsMissingVersionWithoutDownload() throws Exception {
		final Manifest manifest = ManifestHelper.getContainerManifest(project);
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(TEST01, "[3.0.0-4.0.0)")); //$NON-NLS-1$
		ManifestHelper.saveManifest(manifest);

		buildProject();

		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST01).exists());
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST01).isEmpty());
		final IMarker[] markers = findManifestMarkers();
		assertEquals(1, markers.length, () -> describe(markers));
		assertEquals(TEST01, markers[0].getAttribute(LibraryMarkerFactory.MARKER_ATTRIBUTE, null));
	}

	@Test
	void looksUpLibrarySourcesOncePerResolution() throws Exception {
		// test06 requires test05, test05 requires test02 1.0.0, test02 1.0.0 requires test01 1.0.0
		final Manifest manifest = ManifestHelper.getContainerManifest(project);
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(TEST06, V1_0_0));
		ManifestHelper.saveManifest(manifest);
		final int lookupsBefore = MockDownloader.getRegistryInstances();
		new MockDownloader();
		assertEquals(lookupsBefore, MockDownloader.getRegistryInstances());

		buildProject();

		LibraryAssert.assertLibraryLinked(project, TEST06, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		final IMarker[] markers = findManifestMarkers();
		assertEquals(0, markers.length, () -> describe(markers));
		// four libraries are downloaded with the downloaders of one lookup
		assertEquals(1, MockDownloader.getRegistryInstances() - lookupsBefore);
	}

	@Test
	void looksUpLibrarySourcesOnceWhenApplyingLibraryChanges() throws CoreException {
		final int lookupsBefore = MockDownloader.getRegistryInstances();

		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_0_0),
				LibraryChange.createAdd(TEST02, V1_0_0)), project, new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		LibraryAssert.assertLibraryLinked(project, TEST02, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(1, MockDownloader.getRegistryInstances() - lookupsBefore);
	}

	@Test
	void failsToApplyAVersionThatNoSourceOffers() {
		// the source offers test01, but not 1.2.0: Apply must not report success
		// without the library
		final List<LibraryChange> changes = List.of(LibraryChange.createAdd(TEST01, "1.2.0")); //$NON-NLS-1$
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(TEST01), exception::getMessage);
		assertTrue(exception.getMessage().contains("any library source"), exception::getMessage); //$NON-NLS-1$
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST01).isEmpty(), "no other version is installed"); //$NON-NLS-1$
	}

	@Test
	void keepsTheLinkedVersionWhenAnUpdateTargetIsNotOffered() throws CoreException {
		assertChangeKeepsLinkedVersion(V1_0_0, "1.2.0"); //$NON-NLS-1$
	}

	@Test
	void keepsTheLinkedVersionWhenADowngradeTargetIsNotOffered() throws CoreException {
		assertChangeKeepsLinkedVersion(V1_1_0, "0.9.0"); //$NON-NLS-1$
	}

	private void assertChangeKeepsLinkedVersion(final String linkedVersion, final String targetVersion)
			throws CoreException {
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, linkedVersion)), project,
				new NullProgressMonitor());
		LibraryAssert.assertLibraryLinked(project, TEST01, linkedVersion, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		// the linked version stays cached, as it does when a library is relinked in a
		// real workspace
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, linkedVersion, targetVersion));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(targetVersion), exception::getMessage);
		LibraryAssert.assertLibraryLinked(project, TEST01, linkedVersion, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(List.of(new Version(linkedVersion)), LibraryTestFixtures.getExtractedVersions(TEST01));
	}

	@Test
	void doesNotImportALibraryWhoseManifestHasNoProduct() throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		final java.nio.file.Path manifest = Paths
				.get(ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString())
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(TEST01 + "-" + V1_1_0) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
		assertTrue(manifest.toFile().setWritable(true));
		Files.writeString(manifest, "<Manifest><Dependencies/></Manifest>"); //$NON-NLS-1$

		assertFalse(LibraryManager.INSTANCE.importLibrary(project, URI.create(LIB_LOC + TEST01 + "-" + V1_1_0), false, //$NON-NLS-1$
				false));

		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST01).exists());
	}

	@Test
	void keepsTheLinkedVersionWhenTheUpdateTargetCannotBeImported() throws Exception {
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_0_0)), project,
				new NullProgressMonitor());
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		// the target is found in the library folder, but its type folder is missing: it
		// is resolved, but not importable
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		LibraryTestFixtures.deleteTypeFolder(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(TEST01), exception::getMessage);
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertTrue(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST01)
				.getFile(LibraryManager.MANIFEST).exists());
	}

	@Test
	void keepsTheLinkedVersionWhenTheImportOfTheUpdateTargetFails() throws Exception {
		linkTest01AndTest03();
		final LibraryChange update = LibraryChange.createChange(TEST01, V1_0_0, V1_1_0);
		final LibraryChange remove = LibraryChange.createRemove(TEST03, V1_0_0);
		final boolean[] targetBroken = { false };

		// The target of the update passes the import check of the resolution phase,
		// which resolves the targets in the order of the changes. The monitor is told
		// that the removal is resolved after the update is: the type folder of the
		// target is deleted then, so that only the import of the update, which is the
		// first link that is changed, fails.
		final NullProgressMonitor monitor = new NullProgressMonitor() {
			@Override
			public void subTask(final String name) {
				if (remove.getDescription().equals(name) && !targetBroken[0]) {
					try {
						LibraryTestFixtures.deleteTypeFolder(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
						targetBroken[0] = true;
					} catch (final java.io.IOException e) {
						throw new java.io.UncheckedIOException(e);
					}
				}
			}
		};

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(List.of(update, remove), project, monitor));

		assertTrue(targetBroken[0], "the target was not broken after the resolution of the update"); //$NON-NLS-1$
		assertTrue(exception.getMessage().contains("importing") && exception.getMessage().contains(TEST01), //$NON-NLS-1$
				exception::getMessage);
		// the update fails first, so the old link stays and the removal is not applied
		assertPlanNotApplied();
	}

	@Test
	void keepsAllLinkedVersionsWhenTheProjectCannotTakeLinks() throws Exception {
		linkTest01AndTest03();
		final IProjectDescription description = project.getDescription();
		final String[] natures = description.getNatureIds();
		final List<LibraryChange> changes = List.of(LibraryChange.createRemove(TEST03, V1_0_0),
				LibraryChange.createChange(TEST01, V1_0_0, V1_1_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		// without the 4diac nature no library is imported, but a link is removed
		description.setNatureIds(Stream.of(natures).filter(id -> !SystemManager.FORDIAC_PROJECT_NATURE_ID.equals(id))
				.toArray(String[]::new));
		project.setDescription(description, new NullProgressMonitor());
		try {
			final CoreException exception = assertThrows(CoreException.class,
					() -> LibraryChange.performChanges(changes, project, monitor));

			assertTrue(exception.getMessage().contains(TEST01), exception::getMessage);
			assertPlanNotApplied();
		} finally {
			description.setNatureIds(natures);
			project.setDescription(description, new NullProgressMonitor());
		}
	}

	@Test
	void reportsACancelledLookupOfTheLastTargetAsCancellation() throws Exception {
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_0_0)), project,
				new NullProgressMonitor());
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		// the download of the only (and so the last) target is cancelled
		MockDownloader.cancelArchives(MOCK_SOURCE);
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		assertThrows(OperationCanceledException.class, () -> LibraryChange.performChanges(changes, project, monitor));

		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	@Test
	void appliesAllChangesOfAPlan() throws Exception {
		linkTest01AndTest03();

		LibraryChange
				.performChanges(
						List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0),
								LibraryChange.createRemove(TEST03, V1_0_0), LibraryChange.createAdd(TEST02, V1_0_0)),
						project, new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST01, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		LibraryAssert.assertLibraryLinked(project, TEST02, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST03).exists());
	}

	@Test
	void keepsAllLinkedVersionsWhenALaterChangeOfTheApplyIsNotAvailable() throws Exception {
		linkTest01AndTest03();
		// the first changes could be applied, the last one cannot be resolved
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0),
				LibraryChange.createRemove(TEST03, V1_0_0), LibraryChange.createAdd(TEST02, "9.9.9")); //$NON-NLS-1$
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(TEST02), exception::getMessage);
		assertPlanNotApplied();
	}

	@Test
	void keepsAllLinkedVersionsWhenALaterTargetCannotBeImported() throws Exception {
		linkTest01AndTest03();
		// the target of the last change is found in the library folder, but its type
		// folder is missing
		LibraryTestFixtures.extract(TEST02 + "-" + V1_0_0); //$NON-NLS-1$
		LibraryTestFixtures.deleteTypeFolder(TEST02 + "-" + V1_0_0); //$NON-NLS-1$
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0),
				LibraryChange.createRemove(TEST03, V1_0_0), LibraryChange.createAdd(TEST02, V1_0_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(TEST02), exception::getMessage);
		assertPlanNotApplied();
	}

	private void linkTest01AndTest03() throws CoreException {
		LibraryChange.performChanges(
				List.of(LibraryChange.createAdd(TEST01, V1_0_0), LibraryChange.createAdd(TEST03, V1_0_0)), project,
				new NullProgressMonitor());
	}

	private void assertPlanNotApplied() {
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		LibraryAssert.assertLibraryLinked(project, TEST03, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST02).exists());
	}

	@Test
	void removesTheReplacedLinkWhenTheNewLinkIsInAnotherFolder() throws Exception {
		final IFolder oldLink = linkTest01OfTheStandardLibraries();

		LibraryChange.performChanges(List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0)), project,
				new NullProgressMonitor());

		final IFolder newLink = project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST01);
		assertTrue(newLink.isLinked());
		assertEquals(V1_1_0, ManifestHelper.getContainerManifest(newLink).getProduct().getVersionInfo().getVersion());
		assertFalse(oldLink.exists(), "the old link is removed"); //$NON-NLS-1$
		// if both links exist while the new one is imported, the types of the library
		// are lost
		assertNotNull(TypeLibraryManager.INSTANCE.getTypeLibrary(project).find(TEST01 + "::Block"), //$NON-NLS-1$
				"type found after the update"); //$NON-NLS-1$
		project.refreshLocal(IResource.DEPTH_INFINITE, null);
		assertNotNull(TypeLibraryManager.INSTANCE.getTypeLibrary(project).find(TEST01 + "::Block"), //$NON-NLS-1$
				"type found after the refresh"); //$NON-NLS-1$
	}

	@Test
	void changesNothingIfALibraryIsLinkedTwice() throws Exception {
		final IFolder standardLink = linkTest01OfTheStandardLibraries();
		final IFolder externalLink = externalLink(TEST01);
		assertTrue(LibraryManager.INSTANCE.importLibrary(project, URI.create(LIB_LOC + TEST01 + "-" + V1_1_0), false, //$NON-NLS-1$
				false));
		final List<LibraryChange> changes = List.of(LibraryChange.createRemove(TEST01, V1_0_0),
				LibraryChange.createAdd(TEST02, V1_0_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		final String message = exception.getStatus().getMessage();
		assertAll(() -> assertTrue(message.contains("Library " + TEST01 + " "), message), //$NON-NLS-1$ //$NON-NLS-2$
				() -> assertTrue(message.contains(standardLink.getProjectRelativePath().toString()), message),
				() -> assertTrue(message.contains(externalLink.getProjectRelativePath().toString()), message),
				() -> assertTrue(standardLink.isLinked(), "the standard library is still linked"), //$NON-NLS-1$
				() -> assertTrue(externalLink.isLinked(), "the external library is still linked"), //$NON-NLS-1$
				() -> assertTrue(LibraryTestFixtures.getExtractedVersions(TEST02).isEmpty(), "nothing is installed"), //$NON-NLS-1$
				() -> assertFalse(externalLink(TEST02).exists(), "nothing is linked")); //$NON-NLS-1$
	}

	@Test
	void restoresTheReplacedLinkInAnotherFolderWhenTheImportFails() throws Exception {
		final IFolder oldLink = linkTest01OfTheStandardLibraries();
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST03, V1_0_0)), project,
				new NullProgressMonitor());
		final LibraryChange update = LibraryChange.createChange(TEST01, V1_0_0, V1_1_0);
		final LibraryChange remove = LibraryChange.createRemove(TEST03, V1_0_0);
		// the type folder of the target is deleted when the removal is announced, so
		// that the import of the update, the first link that is changed, fails
		final BreakingMonitor monitor = new BreakingMonitor(remove, TEST01 + "-" + V1_1_0); //$NON-NLS-1$

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(List.of(update, remove), project, monitor));

		assertTrue(monitor.broken, "the target was not broken after the resolution of the update"); //$NON-NLS-1$
		assertTrue(exception.getMessage().contains(TEST01) && exception.getMessage().contains("linked again"), //$NON-NLS-1$
				exception::getMessage);
		// The old version is linked again, with its types, and the update has no link.
		// The link is made like any import: the folder of the workspace libraries is
		// linked as an external library, which is not where the fixture linked it.
		assertFalse(oldLink.exists(), "the old link of the fixture was removed"); //$NON-NLS-1$
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		project.refreshLocal(IResource.DEPTH_INFINITE, null);
		assertNotNull(TypeLibraryManager.INSTANCE.getTypeLibrary(project).find(TEST01 + "::Block"), //$NON-NLS-1$
				"type found after the failed update"); //$NON-NLS-1$
		// the update fails first, so the removal is not applied
		LibraryAssert.assertLibraryLinked(project, TEST03, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	@Test
	void reportsAnUnlinkedLibraryIfTheReplacedLinkCannotBeRestored() throws Exception {
		final IFolder oldLink = linkTest01OfTheStandardLibraries();
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST03, V1_0_0)), project,
				new NullProgressMonitor());
		final LibraryChange update = LibraryChange.createChange(TEST01, V1_0_0, V1_1_0);
		final LibraryChange remove = LibraryChange.createRemove(TEST03, V1_0_0);
		// neither the target nor the replaced version can be imported when the update
		// is linked
		final BreakingMonitor monitor = new BreakingMonitor(remove, TEST01 + "-" + V1_1_0, TEST01 + "-" + V1_0_0); //$NON-NLS-1$ //$NON-NLS-2$

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(List.of(update, remove), project, monitor));

		assertTrue(monitor.broken, "the targets were not broken after the resolution of the update"); //$NON-NLS-1$
		assertTrue(exception.getMessage().contains(TEST01) && exception.getMessage().contains("is not linked"), //$NON-NLS-1$
				exception::getMessage);
		assertFalse(oldLink.exists(), "the old link was removed and could not be created again"); //$NON-NLS-1$
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST01).exists());
	}

	@Test
	void unlinksAnAddedLibraryWhoseManifestCannotBeLinked() throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		final IFolder link = externalLink(TEST01);

		final CoreException exception = failToApply(List.of(LibraryChange.createAdd(TEST01, V1_1_0)),
				new ManifestRemover(link, TEST01 + "-" + V1_1_0 + "/", manifestOf(TEST01 + "-" + V1_1_0))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertAll(() -> assertFalse(link.exists(), "the link of the type folder is removed"), //$NON-NLS-1$
				() -> assertImportFailure(exception, "Error while importing Library test01 - 1.1.0")); //$NON-NLS-1$
	}

	@Test
	void linksThePreviousVersionAgainIfTheManifestOfAnUpdateCannotBeLinked() throws Exception {
		final IFolder link = linkTest01WithoutManifest();
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		// the change before the failing one stays applied
		final List<LibraryChange> changes = List.of(LibraryChange.createAdd(TEST03, V1_0_0),
				LibraryChange.createChange(TEST01, V1_0_0, V1_1_0));

		final CoreException exception = failToApply(changes,
				new ManifestRemover(link, TEST01 + "-" + V1_1_0 + "/", manifestOf(TEST01 + "-" + V1_1_0))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertAll(() -> assertImportFailure(exception, "The previous version 1.0.0 is linked again."), //$NON-NLS-1$
				() -> LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0,
						TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME),
				() -> LibraryAssert.assertLibraryLinked(project, TEST03, V1_0_0,
						TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME));
	}

	@Test
	void linksTheStandardLibraryAgainIfTheManifestOfItsReplacementCannotBeLinked() throws Exception {
		final java.nio.file.Path installed = installStandardLibrary(TEST01 + "-" + V1_0_0, TEST01); //$NON-NLS-1$
		try {
			importStandardLibraryFolder(TEST01);
			LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
			final IFolder newLink = externalLink(TEST01);

			final CoreException exception = failToApply(List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0)),
					new ManifestRemover(newLink, TEST01 + "-" + V1_1_0 + "/", manifestOf(TEST01 + "-" + V1_1_0))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

			assertAll(() -> assertImportFailure(exception, "The previous version 1.0.0 is linked again."), //$NON-NLS-1$
					() -> assertFalse(newLink.exists(), "the new link is removed"), //$NON-NLS-1$
					() -> LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0,
							TypeLibraryTags.STANDARD_LIB_FOLDER_NAME));
		} finally {
			uninstallStandardLibrary(installed);
		}
	}

	@Test
	void linksTheExternalLibraryAgainIfTheManifestOfAStandardLibraryCannotBeLinked() throws Exception {
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_1_0)), project,
				new NullProgressMonitor());
		final java.nio.file.Path installed = installStandardLibrary(TEST01 + "-" + V1_0_0, TEST01); //$NON-NLS-1$
		try {
			withBundledStandardLibrary(TEST01, () -> {
				final IFolder newLink = standardLink(TEST01);

				final CoreException exception = failToApply(List.of(LibraryChange.createChange(TEST01, V1_1_0, V1_0_0)),
						new ManifestRemover(newLink, TEST01 + "/", installed.resolve(LibraryManager.MANIFEST))); //$NON-NLS-1$

				assertAll(() -> assertImportFailure(exception, "The previous version 1.1.0 is linked again."), //$NON-NLS-1$
						() -> assertFalse(newLink.exists(), "the new link is removed"), //$NON-NLS-1$
						() -> LibraryAssert.assertLibraryLinked(project, TEST01, V1_1_0,
								TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME));
			});
		} finally {
			uninstallStandardLibrary(installed);
		}
	}

	@Test
	void reportsAnUnlinkedLibraryIfNeitherManifestCanBeLinked() throws Exception {
		final IFolder link = linkTest01WithoutManifest();
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$

		final CoreException exception = failToApply(List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0)),
				new ManifestRemover(link, TEST01 + "-" + V1_1_0 + "/", manifestOf(TEST01 + "-" + V1_1_0), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						manifestOf(TEST01 + "-" + V1_0_0))); //$NON-NLS-1$

		assertAll(
				() -> assertImportFailure(exception,
						"Library test01 is not linked: the previous version 1.0.0 could not be linked again."), //$NON-NLS-1$
				() -> assertFalse(link.exists(), "no half of a link is left")); //$NON-NLS-1$
	}

	@Test
	void removesBothHalfLinksIfTheReplacedLibraryCannotBeLinkedAgain() throws Exception {
		final java.nio.file.Path installed = installStandardLibrary(TEST01 + "-" + V1_0_0, TEST01); //$NON-NLS-1$
		try {
			final IFolder oldLink = importStandardLibraryFolder(TEST01);
			LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
			final IFolder newLink = externalLink(TEST01);
			// the manifest of the new version fails first, then the one of the old version
			// after its type folder is linked again
			final ManifestRemover breakNew = new ManifestRemover(newLink, TEST01 + "-" + V1_1_0 + "/", //$NON-NLS-1$ //$NON-NLS-2$
					manifestOf(TEST01 + "-" + V1_1_0)); //$NON-NLS-1$
			final ManifestRemover breakOld = new ManifestRemover(oldLink, TEST01 + "/", //$NON-NLS-1$
					installed.resolve(LibraryManager.MANIFEST)).after(breakNew);

			final CoreException exception = failToApply(List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0)),
					breakNew, breakOld);

			assertAll(
					() -> assertImportFailure(exception,
							"Library test01 is not linked: the previous version 1.0.0 could not be linked again."), //$NON-NLS-1$
					() -> assertFalse(newLink.exists(), "no half of the new link is left"), //$NON-NLS-1$
					() -> assertFalse(oldLink.exists(), "no half of the old link is left")); //$NON-NLS-1$
		} finally {
			uninstallStandardLibrary(installed);
		}
	}

	@Test
	void removesBothHalfLinksIfTheRestoreUsesAnotherFolderThanTheReplacedLink() throws Exception {
		// a link of the standard folder that refers to a workspace library, so the
		// restore links into the external folder
		final IFolder oldLink = linkTest01OfTheStandardLibraries();
		final IFolder newLink = externalLink(TEST01);
		final ManifestRemover breakNew = new ManifestRemover(newLink, TEST01 + "-" + V1_1_0 + "/", //$NON-NLS-1$ //$NON-NLS-2$
				manifestOf(TEST01 + "-" + V1_1_0)); //$NON-NLS-1$
		final ManifestRemover breakOld = new ManifestRemover(newLink, TEST01 + "-" + V1_0_0 + "/", //$NON-NLS-1$ //$NON-NLS-2$
				manifestOf(TEST01 + "-" + V1_0_0)).after(breakNew); //$NON-NLS-1$

		final CoreException exception = failToApply(List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0)),
				breakNew, breakOld);

		assertAll(
				() -> assertImportFailure(exception,
						"Library test01 is not linked: the previous version 1.0.0 could not be linked again."), //$NON-NLS-1$
				() -> assertFalse(newLink.exists(), "no half of a link is left in the external folder"), //$NON-NLS-1$
				() -> assertFalse(oldLink.exists(), "the old link is removed")); //$NON-NLS-1$
	}

	@Test
	void removesTheHalfLinkIfThePreviousVersionIsLinkedAgainInAnotherFolder() throws Exception {
		// a link of the standard folder that refers to a workspace library, without
		// the link of its manifest
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		final IFolder oldLink = standardLink(TEST01);
		oldLink.createLink(URI.create(LIB_LOC + TEST01 + "-" + V1_1_0 + "/" + LibraryManager.LIB_TYPELIB_FOLDER_NAME), //$NON-NLS-1$ //$NON-NLS-2$
				IResource.REPLACE, null);
		final java.nio.file.Path installed = installStandardLibrary(TEST01 + "-" + V1_0_0, TEST01); //$NON-NLS-1$
		try {
			withBundledStandardLibrary(TEST01, () -> {
				final CoreException exception = failToApply(List.of(LibraryChange.createChange(TEST01, V1_1_0, V1_0_0)),
						new ManifestRemover(oldLink, TEST01 + "/", installed.resolve(LibraryManager.MANIFEST))); //$NON-NLS-1$

				assertAll(() -> assertImportFailure(exception, "The previous version 1.1.0 is linked again."), //$NON-NLS-1$
						() -> assertFalse(oldLink.exists(), "no half of the new link is left"), //$NON-NLS-1$
						() -> LibraryAssert.assertLibraryLinked(project, TEST01, V1_1_0,
								TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME));
			});
		} finally {
			uninstallStandardLibrary(installed);
		}
	}

	@Test
	void reportsThatTheHalfLinkOfAnAddedLibraryCannotBeRemoved() throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		final IFolder link = externalLink(TEST01);
		final java.io.File description = project.getFile(IProjectDescription.DESCRIPTION_FILE_NAME).getLocation()
				.toFile();
		// once the type folder is linked the description of the project is read only:
		// the manifest cannot be linked and the link of the type folder cannot be
		// removed
		final IResourceChangeListener readOnly = _ -> {
			if (link.isLinked() && link.getRawLocationURI().getPath().contains(TEST01 + "-" + V1_1_0 + "/")) { //$NON-NLS-1$ //$NON-NLS-2$
				description.setWritable(false);
			}
		};
		final NullProgressMonitor monitor = new NullProgressMonitor();
		ResourcesPlugin.getWorkspace().addResourceChangeListener(readOnly, IResourceChangeEvent.POST_CHANGE);
		try {
			final CoreException exception = assertThrows(CoreException.class, () -> LibraryChange
					.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_1_0)), project, monitor));

			assertAll(() -> assertImportFailure(exception,
					"The previous state could not be restored: the new link of library test01 could not be removed, check the libraries of the project."), //$NON-NLS-1$
					() -> assertTrue(link.isLinked(), "the link of the type folder is left")); //$NON-NLS-1$
		} finally {
			ResourcesPlugin.getWorkspace().removeResourceChangeListener(readOnly);
			description.setWritable(true);
		}
	}

	private IFolder externalLink(final String symbolicName) {
		return project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(symbolicName);
	}

	private IFolder standardLink(final String symbolicName) throws CoreException {
		final IFolder standardFolder = project.getFolder(TypeLibraryTags.STANDARD_LIB_FOLDER_NAME);
		if (!standardFolder.exists()) {
			standardFolder.create(true, true, null);
		}
		return standardFolder.getFolder(symbolicName);
	}

	/**
	 * Links test01 1.0.0 as an external library, without the link of its manifest.
	 */
	private IFolder linkTest01WithoutManifest() throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_0_0); //$NON-NLS-1$
		final IFolder link = externalLink(TEST01);
		link.createLink(URI.create(LIB_LOC + TEST01 + "-" + V1_0_0 + "/" + LibraryManager.LIB_TYPELIB_FOLDER_NAME), //$NON-NLS-1$ //$NON-NLS-2$
				IResource.REPLACE, null);
		return link;
	}

	/** Links a library of {@link #installStandardLibrary} into the project. */
	private IFolder importStandardLibraryFolder(final String symbolicName) throws CoreException {
		final IFolder link = standardLink(symbolicName);
		assertTrue(
				LibraryManager.INSTANCE.importLibrary(project, bundledStandardLibraryUri(symbolicName), false, false));
		return link;
	}

	/**
	 * Copies an extracted library into the standard libraries of the installation,
	 * which is a folder of the test runtime.
	 */
	private static java.nio.file.Path installStandardLibrary(final String archive, final String symbolicName)
			throws Exception {
		LibraryTestFixtures.extract(archive);
		final Field field = LibraryManager.class.getDeclaredField("standardLibraryPath"); //$NON-NLS-1$
		field.setAccessible(true);
		final java.nio.file.Path source = manifestOf(archive).getParent();
		final java.nio.file.Path installed = ((java.nio.file.Path) field.get(LibraryManager.INSTANCE))
				.resolve(symbolicName);
		Files.createDirectories(installed.getParent());
		try (Stream<java.nio.file.Path> files = Files.walk(source)) {
			for (final java.nio.file.Path file : files.toList()) {
				Files.copy(file, installed.resolve(source.relativize(file)));
			}
		}
		return installed;
	}

	private static void uninstallStandardLibrary(final java.nio.file.Path installed) throws java.io.IOException {
		try (Stream<java.nio.file.Path> files = Files.walk(installed)) {
			for (final java.nio.file.Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
				// extracted library files are read only
				file.toFile().setWritable(true);
				Files.delete(file);
			}
		}
	}

	private static java.nio.file.Path manifestOf(final String archive) {
		return Paths.get(ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString())
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(archive).resolve(LibraryManager.MANIFEST);
	}

	/**
	 * Applies changes that fail, while the removers are told about every change of
	 * the workspace. All of them have to act.
	 */
	private CoreException failToApply(final List<LibraryChange> changes, final ManifestRemover... removers) {
		final NullProgressMonitor monitor = new NullProgressMonitor();
		Stream.of(removers).forEach(remover -> ResourcesPlugin.getWorkspace().addResourceChangeListener(remover,
				IResourceChangeEvent.POST_CHANGE));
		try {
			final CoreException exception = assertThrows(CoreException.class,
					() -> LibraryChange.performChanges(changes, project, monitor));
			assertTrue(Stream.of(removers).allMatch(remover -> remover.removed), "the manifests are deleted"); //$NON-NLS-1$
			return exception;
		} finally {
			Stream.of(removers).forEach(ResourcesPlugin.getWorkspace()::removeResourceChangeListener);
		}
	}

	/** The error states what happened and keeps the failure of the link. */
	private static void assertImportFailure(final CoreException exception, final String expected) {
		final String message = exception.getStatus().getMessage();
		assertTrue(message.endsWith(expected), message);
		assertTrue(exception.getStatus().getException() instanceof CoreException, "the cause of the failure"); //$NON-NLS-1$
	}

	/**
	 * Deletes manifest files as soon as a folder of the project links the given
	 * target: the link of the type folder exists then, the link of the manifest is
	 * made next and fails without its file. The links are made in the thread of the
	 * test, which is told about the first one before it makes the second one.
	 */
	private static final class ManifestRemover implements IResourceChangeListener {
		private final IFolder folder;
		private final String target;
		private final java.nio.file.Path[] manifests;
		private ManifestRemover previous;
		boolean removed;

		ManifestRemover(final IFolder folder, final String target, final java.nio.file.Path... manifests) {
			this.folder = folder;
			this.target = target;
			this.manifests = manifests;
		}

		/** Lets this remover act only after the other one has. */
		ManifestRemover after(final ManifestRemover other) {
			previous = other;
			return this;
		}

		@Override
		public void resourceChanged(final IResourceChangeEvent event) {
			if (!removed && (previous == null || previous.removed) && folder.isLinked()
					&& folder.getRawLocationURI().getPath().contains(target)) {
				// extracted library files are read only
				removed = Stream.of(manifests).map(java.nio.file.Path::toFile)
						.allMatch(manifest -> manifest.setWritable(true) && manifest.delete());
			}
		}
	}

	/**
	 * Extracts test01 1.0.0 and 1.1.0, and links 1.0.0 as a standard library: the
	 * library folder of the project links 1.1.0 as an external library.
	 */
	private IFolder linkTest01OfTheStandardLibraries() throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_0_0); //$NON-NLS-1$
		LibraryTestFixtures.extract(TEST01 + "-" + V1_1_0); //$NON-NLS-1$
		final IFolder standardFolder = project.getFolder(TypeLibraryTags.STANDARD_LIB_FOLDER_NAME);
		if (!standardFolder.exists()) {
			standardFolder.create(true, true, null);
		}
		final IFolder oldLink = standardFolder.getFolder(TEST01);
		oldLink.createLink(URI.create(LIB_LOC + TEST01 + "-" + V1_0_0 + "/" + LibraryManager.LIB_TYPELIB_FOLDER_NAME), //$NON-NLS-1$ //$NON-NLS-2$
				IResource.REPLACE, null);
		oldLink.getFile(LibraryManager.MANIFEST).createLink(
				URI.create(LIB_LOC + TEST01 + "-" + V1_0_0 + "/" + LibraryManager.MANIFEST), //$NON-NLS-1$ //$NON-NLS-2$
				IResource.HIDDEN | IResource.REPLACE, null);
		assertTrue(oldLink.isLinked() && oldLink.getFile(LibraryManager.MANIFEST).exists());
		return oldLink;
	}

	/**
	 * A monitor that deletes the type folders of extracted libraries when the
	 * description of a change is announced: the changes are resolved in their
	 * order, so the targets of the earlier changes have passed the import check by
	 * then.
	 */
	private static final class BreakingMonitor extends NullProgressMonitor {
		private final String announced;
		private final String[] archives;
		boolean broken;

		BreakingMonitor(final LibraryChange change, final String... archives) {
			this.announced = change.getDescription();
			this.archives = archives;
		}

		@Override
		public void subTask(final String name) {
			if (announced.equals(name) && !broken) {
				try {
					for (final String archive : archives) {
						LibraryTestFixtures.deleteTypeFolder(archive);
					}
					broken = true;
				} catch (final java.io.IOException e) {
					throw new java.io.UncheckedIOException(e);
				}
			}
		}
	}

	@Test
	void refusesAnArchiveWithOtherDependenciesThanPlanned() throws Exception {
		linkTest01AndTest03();
		// the plan showed test02 1.1.0 with the dependencies of test02 1.0.0
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		add.setPlannedDependencies(Map.of(TEST01, VersionComparator.parseVersionRange(V1_0_0)));
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0),
				LibraryChange.createRemove(TEST03, V1_0_0), add);
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(
				exception.getMessage().contains(TEST02) && exception.getMessage().contains("planned version requires"), //$NON-NLS-1$
				exception::getMessage);
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST02).isEmpty(), "the archive is not installed"); //$NON-NLS-1$
		assertPlanNotApplied();
	}

	@Test
	void refusesAnArchiveThatRequiresMoreThanPlanned() {
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		add.setPlannedDependencies(Map.of());
		final List<LibraryChange> changes = List.of(add);
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains("requires test01 [1.0.0-2.0.0)") //$NON-NLS-1$
				&& exception.getMessage().contains("requires no libraries"), exception::getMessage); //$NON-NLS-1$
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST02).isEmpty(), "the archive is not installed"); //$NON-NLS-1$
	}

	@Test
	void appliesAnArchiveWithThePlannedDependencies() throws CoreException {
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		add.setPlannedDependencies(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)"))); //$NON-NLS-1$

		LibraryChange.performChanges(List.of(add), project, new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST02, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	@Test
	void appliesARepublishedVersionAfterTheNextLookup() throws Exception {
		// the source published test02 1.1.0 again: the catalogue first read a manifest
		// with another dependency than the archive has
		final java.nio.file.Path download = LibraryTestFixtures.getDownloadFolder().resolve(TEST02_ARCHIVE)
				.resolve(LibraryManager.MANIFEST);
		final String manifest = Files
				.readString(new MockDownloader().downloadManifest(TEST02, new Version(V1_1_0), null).result());
		final AtomicReference<String> range = new AtomicReference<>("[1.0.0-1.0.0]"); //$NON-NLS-1$
		final MockDownloaderProvider source = new MockDownloaderProvider(List.of());
		source.configure(new MockEndpoint("Endpoint") { //$NON-NLS-1$
			@Override
			public DownloadResult<java.nio.file.Path> downloadManifest(final String symbolicName, final Version version,
					final IProgressMonitor monitor) {
				if (!TEST02.equals(symbolicName) || !new Version(V1_1_0).equals(version)) {
					return super.downloadManifest(symbolicName, version, monitor);
				}
				try {
					Files.createDirectories(download.getParent());
					Files.writeString(download, manifest.replace("[1.0.0-2.0.0)", range.get())); //$NON-NLS-1$
				} catch (final java.io.IOException e) {
					return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
				}
				return new DownloadResult<>(download);
			}
		});
		final OnlineLibraryProvider catalogue = new OnlineLibraryProvider(
				new LibraryPackageDownloaderProvider(List.of(source)));
		try {
			catalogue.refresh(new NullProgressMonitor(), true);
			range.set("[1.0.0-2.0.0)"); //$NON-NLS-1$
			final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
			add.setPlannedDependencies(catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
			assertThrows(CoreException.class,
					() -> LibraryChange.performChanges(List.of(add), project, new NullProgressMonitor()));

			catalogue.refresh(new NullProgressMonitor(), true);
			add.setPlannedDependencies(catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
			LibraryChange.performChanges(List.of(add), project, new NullProgressMonitor());

			LibraryAssert.assertLibraryLinked(project, TEST02, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		} finally {
			LibraryTestFixtures.deleteCachedManifests(TEST02, new Version(V1_1_0));
		}
	}

	@Test
	void appliesAnInstalledVersionWithARequirementWithoutName() throws Exception {
		LibraryTestFixtures.extract(TEST02_ARCHIVE);
		final LibraryRecord installed = LibraryManager.INSTANCE.getExtractedLibraries().get(TEST02).getFirst();
		final java.nio.file.Path manifest = installed.path().resolve(LibraryManager.MANIFEST);
		// installed libraries are read-only
		assertTrue(manifest.toFile().setWritable(true));
		Files.writeString(manifest, Files.readString(manifest).replace("</Dependencies>", //$NON-NLS-1$
				"<Required Version=\"1.0.0\"/></Dependencies>")); //$NON-NLS-1$
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		add.setPlannedDependencies(LibraryDescriptor.fromRecord(installed, true).dependencies());

		LibraryChange.performChanges(List.of(add), project, new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST02, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	@Test
	void refusesAnInstalledVersionWithOtherDependenciesThanPlanned() throws Exception {
		LibraryTestFixtures.extract(TEST02_ARCHIVE);
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		add.setPlannedDependencies(Map.of(TEST01, VersionComparator.parseVersionRange(V1_0_0)));
		final List<LibraryChange> changes = List.of(add);
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(
				exception.getMessage().contains(TEST02) && exception.getMessage().contains("planned version requires"), //$NON-NLS-1$
				exception::getMessage);
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST02).exists());
	}

	@Test
	void appliesAnInstalledVersionWithThePlannedDependencies() throws Exception {
		LibraryTestFixtures.extract(TEST02_ARCHIVE);
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		add.setPlannedDependencies(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)"))); //$NON-NLS-1$

		LibraryChange.performChanges(List.of(add), project, new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST02, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	@Test
	void doesNotCheckTheDependenciesOfAChangeWithoutPlan() throws CoreException {
		// a change that nobody planned has no planned dependencies: nothing is compared
		final LibraryChange add = LibraryChange.createAdd(TEST02, V1_1_0);
		assertNull(add.getPlannedDependencies());

		LibraryChange.performChanges(List.of(add), project, new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST02, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	@Test
	void keepsTheLinkAndSubstitutesNoVersionWhenTheSelectedVersionBecomesUnavailable() throws Exception {
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_0_0)), project,
				new NullProgressMonitor());
		// the plan offered test01 1.1.0, but no source lists it when it is applied
		MockDownloader.hideCatalogue(MOCK_SOURCE);
		MockDownloader.hideCatalogue(MockDownloaderProvider.FIXTURE_ENDPOINT);
		final List<LibraryChange> changes = List.of(LibraryChange.createChange(TEST01, V1_0_0, V1_1_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(TEST01) && exception.getMessage().contains(V1_1_0),
				exception::getMessage);
		LibraryAssert.assertLibraryLinked(project, TEST01, V1_0_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(List.of(new Version(V1_0_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
	}

	@Test
	void doesNotInstallFromALaterSourceWhenTheFirstListingSourceFails() {
		// both sources list test01 1.1.0, the archive of the first one cannot be
		// downloaded
		MockDownloader.failArchives(MOCK_SOURCE);
		final List<LibraryChange> changes = List.of(LibraryChange.createAdd(TEST01, V1_1_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		assertTrue(exception.getMessage().contains(TEST01), exception::getMessage);
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST01).isEmpty(), "no later source delivers the archive"); //$NON-NLS-1$
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST01).exists());
	}

	@Test
	void refusesAnArchiveOfAnotherVersionForAnExactVersion() throws Exception {
		// the source lists test02 1.1.0, but delivers the archive of test02 1.0.0
		MockDownloader.deliverArchive(MOCK_SOURCE, TEST02, V1_1_0,
				LibraryTestFixtures.getArchivePath(TEST02 + "-" + V1_0_0)); //$NON-NLS-1$

		assertExactVersionRefused(TEST02, V1_1_0, "library test02 " + V1_0_0);
	}

	@Test
	void refusesAnArchiveOfAnotherLibraryForAnExactVersion() throws Exception {
		// the source lists test02 1.1.0, but delivers the archive of test03 1.0.0
		MockDownloader.deliverArchive(MOCK_SOURCE, TEST02, V1_1_0,
				LibraryTestFixtures.getArchivePath(TEST03 + "-" + V1_0_0)); //$NON-NLS-1$

		assertExactVersionRefused(TEST02, V1_1_0, "library test03 " + V1_0_0);
	}

	@Test
	void doesNotReplaceTheFolderOfAnotherLibrary() throws Exception {
		assertFolderOfAnotherLibraryIsNotReplaced(TEST01 + "-" + V1_0_0); //$NON-NLS-1$
	}

	@Test
	void doesNotReplaceTheFolderOfAnotherLibraryWithAnotherCase() throws Exception {
		final String folder = TEST01 + "-" + V1_0_0; //$NON-NLS-1$
		LibraryTestFixtures.extract(folder);
		final java.nio.file.Path libraries = Paths
				.get(ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString())
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY);
		// on a file system that is not case-sensitive (Windows, macOS by default) the
		// folder in upper case is the installed one, on others it does not exist
		final java.nio.file.Path upperCase = libraries.resolve(folder.toUpperCase(Locale.ROOT));
		assumeTrue(!Files.notExists(upperCase) && Files.isSameFile(libraries.resolve(folder), upperCase),
				"the file system is case-sensitive"); //$NON-NLS-1$

		assertFolderOfAnotherLibraryIsNotReplaced(folder.toUpperCase(Locale.ROOT));
	}

	@Test
	void aDownloadWithoutARequestedVersionDoesNotReplaceTheFolderOfAnotherLibrary() throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_0_0); //$NON-NLS-1$
		final java.nio.file.Path installedManifest = Paths
				.get(ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString())
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(TEST01 + "-" + V1_0_0) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
		final String manifestBefore = Files.readString(installedManifest);
		// the source delivers the archive of test02 in the folder of test01 1.0.0
		final java.nio.file.Path delivered = renameArchiveFolder(TEST02_ARCHIVE, TEST01 + "-" + V1_0_0); //$NON-NLS-1$
		try {
			MockDownloader.deliverArchive(MOCK_SOURCE, TEST02, V1_1_0, delivered);

			// no version is requested: the download is not restricted to one version. The
			// next source delivers test02 in a folder of its own
			final java.net.URI installed = LibraryManager.INSTANCE.getLibraryURI(project, TEST02, null,
					new NullProgressMonitor());
			assertNotNull(installed);
			assertTrue(installed.toString().endsWith(TEST02 + "-" + V1_1_0), installed::toString); //$NON-NLS-1$
		} finally {
			Files.deleteIfExists(delivered);
		}

		assertEquals(manifestBefore, Files.readString(installedManifest));
		assertEquals(List.of(new Version(V1_0_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
	}

	/**
	 * test01 1.0.0 is installed. The source lists test02 1.1.0 and delivers an
	 * archive of it whose folder is named {@code archiveFolder}.
	 */
	private void assertFolderOfAnotherLibraryIsNotReplaced(final String archiveFolder) throws Exception {
		LibraryTestFixtures.extract(TEST01 + "-" + V1_0_0); //$NON-NLS-1$
		final java.nio.file.Path installedManifest = Paths
				.get(ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString())
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(TEST01 + "-" + V1_0_0) //$NON-NLS-1$
				.resolve(LibraryManager.MANIFEST);
		final String manifestBefore = Files.readString(installedManifest);
		final java.nio.file.Path delivered = renameArchiveFolder(TEST02_ARCHIVE, archiveFolder);
		try {
			MockDownloader.deliverArchive(MOCK_SOURCE, TEST02, V1_1_0, delivered);

			assertNull(LibraryManager.INSTANCE.getLibraryURI(project, TEST02, new Version(V1_1_0),
					new NullProgressMonitor()));
			final List<LibraryChange> changes = List.of(LibraryChange.createAdd(TEST02, V1_1_0));
			final NullProgressMonitor monitor = new NullProgressMonitor();
			assertThrows(CoreException.class, () -> LibraryChange.performChanges(changes, project, monitor));
		} finally {
			Files.deleteIfExists(delivered);
		}

		assertEquals(manifestBefore, Files.readString(installedManifest));
		assertEquals(List.of(new Version(V1_0_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST02).isEmpty(), "test02 is not installed"); //$NON-NLS-1$
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(TEST02).exists());
	}

	/**
	 * Copies a test archive into a new temporary one whose entries are in another
	 * folder.
	 */
	private static java.nio.file.Path renameArchiveFolder(final String archive, final String folder) throws Exception {
		final java.nio.file.Path renamed = Files.createTempFile(folder, ".zip"); //$NON-NLS-1$
		try (ZipFile source = new ZipFile(LibraryTestFixtures.getArchivePath(archive).toFile());
				ZipOutputStream target = new ZipOutputStream(Files.newOutputStream(renamed))) {
			for (final ZipEntry entry : Collections.list(source.entries())) {
				final String name = folder + entry.getName().substring(entry.getName().indexOf('/'));
				target.putNextEntry(new ZipEntry(name));
				if (!entry.isDirectory()) {
					source.getInputStream(entry).transferTo(target);
				}
				target.closeEntry();
			}
		}
		return renamed;
	}

	private void assertExactVersionRefused(final String symbolicName, final String version, final String delivered) {
		assertNull(LibraryManager.INSTANCE.getLibraryURI(project, symbolicName, new Version(version),
				new NullProgressMonitor()));
		assertTrue(LibraryTestFixtures.getExtractedVersions(symbolicName).isEmpty(), "no version is installed"); //$NON-NLS-1$
		assertTrue(LibraryTestFixtures.getExtractedVersions(TEST03).isEmpty(), "no other library is installed"); //$NON-NLS-1$

		final List<LibraryChange> changes = List.of(LibraryChange.createAdd(symbolicName, version));
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		// the message names the archive that was delivered
		assertTrue(exception.getMessage().contains(symbolicName), exception::getMessage);
		assertTrue(exception.getMessage().contains(delivered), exception::getMessage);
		assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(symbolicName).exists());
	}

	@Test
	void namesTheCauseWhenAListedVersionCannotBeDownloaded() {
		MockDownloader.failArchives(MOCK_SOURCE);
		final List<LibraryChange> changes = List.of(LibraryChange.createAdd(TEST01, V1_1_0));
		final NullProgressMonitor monitor = new NullProgressMonitor();

		final CoreException exception = assertThrows(CoreException.class,
				() -> LibraryChange.performChanges(changes, project, monitor));

		// the source lists the version: it is not "not available", the download failed
		assertTrue(exception.getMessage().contains(MOCK_SOURCE), exception::getMessage);
		assertTrue(exception.getMessage().contains("download failed"), exception::getMessage); //$NON-NLS-1$
		assertFalse(exception.getMessage().contains("any library source"), exception::getMessage); //$NON-NLS-1$
	}

	@Test
	void installsFromALaterSourceIfTheFirstDoesNotListTheVersion() throws CoreException {
		// a source that does not list the version is skipped, also if it would fail
		MockDownloader.hideCatalogue(MOCK_SOURCE);

		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, V1_1_0)), project,
				new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST01, V1_1_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(List.of(new Version(V1_1_0)), LibraryTestFixtures.getExtractedVersions(TEST01));
	}

	@Test
	void builderStillUsesALaterSourceWhenTheFirstFails() throws Exception {
		// resolving a range, as opposed to applying an exact version, falls through to
		// the next source
		MockDownloader.failArchives(MOCK_SOURCE);
		final Manifest manifest = ManifestHelper.getContainerManifest(project);
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(TEST01, "[1.0.0-2.0.0)")); //$NON-NLS-1$
		ManifestHelper.saveManifest(manifest);

		buildProject();

		LibraryAssert.assertLibraryLinked(project, TEST01, V1_5_0, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		final IMarker[] markers = findManifestMarkers();
		assertEquals(0, markers.length, () -> describe(markers));
	}

	@Test
	void updateLinksACachedVersionThatNoSourceOffers() throws Exception {
		assertChangeLinksCachedVersion(V1_0_0, V1_1_0);
	}

	@Test
	void downgradeLinksACachedVersionThatNoSourceOffers() throws Exception {
		assertChangeLinksCachedVersion(V1_5_0, V1_1_0);
	}

	private void assertChangeLinksCachedVersion(final String linkedVersion, final String targetVersion)
			throws Exception {
		LibraryChange.performChanges(List.of(LibraryChange.createAdd(TEST01, linkedVersion)), project,
				new NullProgressMonitor());
		LibraryTestFixtures.extract(TEST01 + "-" + targetVersion); //$NON-NLS-1$
		MockDownloader.hideCatalogue(MOCK_SOURCE);
		MockDownloader.hideCatalogue(MockDownloaderProvider.FIXTURE_ENDPOINT);

		LibraryChange.performChanges(List.of(LibraryChange.createChange(TEST01, linkedVersion, targetVersion)), project,
				new NullProgressMonitor());

		LibraryAssert.assertLibraryLinked(project, TEST01, targetVersion, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
		assertEquals(Set.of(new Version(linkedVersion), new Version(targetVersion)),
				Set.copyOf(LibraryTestFixtures.getExtractedVersions(TEST01)));
	}

	@Test
	void doesNotLinkAnotherBundledStandardLibraryVersion() throws Exception {
		withBundledStandardLibrary(() -> {
			final URI uri = LibraryManager.INSTANCE.getLibraryURI(project, TEST_STANDARD_LIBRARY, new Version(V1_1_0),
					new NullProgressMonitor());

			assertNull(uri);
		});
	}

	@Test
	void linksTheRequestedBundledStandardLibraryVersion() throws Exception {
		final int lookupsBefore = MockDownloader.getRegistryInstances();
		withBundledStandardLibrary(() -> {
			final URI uri = LibraryManager.INSTANCE.getLibraryURI(project, TEST_STANDARD_LIBRARY, new Version(V1_0_0),
					new NullProgressMonitor());

			assertEquals(bundledStandardLibraryUri(), uri);
		});
		assertEquals(lookupsBefore, MockDownloader.getRegistryInstances(), "a bundled library is not downloaded"); //$NON-NLS-1$
	}

	@Test
	void doesNotTakeAnExternalVersionOfABundledStandardLibraryName() throws Exception {
		// a source offers test01 1.1.0, but a library of this name is bundled as 1.0.0:
		// the libraries of the distribution are not replaced by another version from a
		// source, as before
		withBundledStandardLibrary(TEST01, () -> {
			final int lookupsBefore = MockDownloader.getRegistryInstances();

			final URI uri = LibraryManager.INSTANCE.getLibraryURI(project, TEST01, new Version(V1_1_0),
					new NullProgressMonitor());

			assertNull(uri);
			assertEquals(lookupsBefore, MockDownloader.getRegistryInstances(), "no source is asked"); //$NON-NLS-1$
			assertEquals(List.of(), LibraryTestFixtures.getExtractedVersions(TEST01));
		});
	}

	private static URI bundledStandardLibraryUri() {
		return bundledStandardLibraryUri(TEST_STANDARD_LIBRARY);
	}

	private static URI bundledStandardLibraryUri(final String symbolicName) {
		return URI.create("ECLIPSE_HOME/" + TypeLibraryTags.TYPE_LIBRARY + "/" + symbolicName); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * Runs the action with a standard library of version 1.0.0 in the bundled
	 * libraries.
	 */
	private static void withBundledStandardLibrary(final ThrowingRunnable action) throws Exception {
		withBundledStandardLibrary(TEST_STANDARD_LIBRARY, action);
	}

	/**
	 * Runs the action with a library of the given name and version 1.0.0 in the
	 * bundled standard libraries.
	 */
	@SuppressWarnings("unchecked")
	private static void withBundledStandardLibrary(final String symbolicName, final ThrowingRunnable action)
			throws Exception {
		final Field field = LibraryManager.class.getDeclaredField("stdlibraries"); //$NON-NLS-1$
		field.setAccessible(true);
		final Map<String, List<LibraryRecord>> standardLibraries = (Map<String, List<LibraryRecord>>) field
				.get(LibraryManager.INSTANCE);
		standardLibraries.put(symbolicName, List.of(new LibraryRecord(symbolicName, symbolicName, V1_0_0, "", //$NON-NLS-1$
				Paths.get(symbolicName), bundledStandardLibraryUri(symbolicName))));
		try {
			action.run();
		} finally {
			standardLibraries.remove(symbolicName);
		}
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	@SuppressWarnings("static-method")
	@Test
	void catalogueReadsFixtureManifests() {
		assertFalse(Files.exists(LibraryTestFixtures.getDownloadFolder().resolve(TEST02_ARCHIVE)),
				"a cached manifest would bypass the downloader"); //$NON-NLS-1$

		final OnlineLibraryProvider provider = new OnlineLibraryProvider();
		final IStatus status = provider.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(Map.of(TEST01, VersionComparator.parseVersionRange("[1.0.0-2.0.0)")), //$NON-NLS-1$
				provider.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies());
		assertEquals(Map.of(), provider.getLibrary(TEST01, new Version(V1_5_0)).orElseThrow().dependencies());
	}

	@Test
	void theCatalogueDoesNotReplaceTheArchiveTheInstallationUses() throws Exception {
		final SharedFileSource source = enableArchiveFallback();
		final OnlineLibraryProvider catalogue = catalogueOf(source);
		final CountDownLatch applyDownloaded = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		holdTheInstallationAfterItsDownload(applyDownloaded, release);
		final ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			final Future<URI> apply = executor.submit(() -> LibraryManager.INSTANCE.getLibraryURI(project, TEST02,
					new Version(V1_1_0), new NullProgressMonitor()));
			assertTrue(applyDownloaded.await(10, TimeUnit.SECONDS), "the installation downloaded the archive"); //$NON-NLS-1$
			final Future<IStatus> refresh = executor.submit(() -> catalogue.refresh(new NullProgressMonitor(), true));

			// the catalogue has to wait until the installation has finished with the
			// archive
			final boolean downloadedWhileInstalling = source.downloadEntered.await(1, TimeUnit.SECONDS);
			release.countDown();
			final URI uri = apply.get(10, TimeUnit.SECONDS);
			final IStatus status = refresh.get(10, TimeUnit.SECONDS);

			final String installed = Files.readString(installedManifest(TEST02_ARCHIVE));
			assertFalse(installed.contains(CATALOGUE_DEPENDENCY), "not the archive of the catalogue"); //$NON-NLS-1$
			assertTrue(installed.contains(TEST01), "the installation extracts the archive it downloaded"); //$NON-NLS-1$
			assertNotNull(uri);
			assertFalse(downloadedWhileInstalling, "the catalogue waits for the installation"); //$NON-NLS-1$
			assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
			assertEquals(Set.of(CATALOGUE_DEPENDENCY),
					catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies().keySet());
			assertFalse(Files.exists(sharedArchive(TEST02, new Version(V1_1_0))),
					"the archive is deleted after reading"); //$NON-NLS-1$
		} finally {
			release.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	void theCatalogueLeavesTheWaitForTheArchiveIfItIsCancelled() throws Exception {
		final SharedFileSource source = enableArchiveFallback();
		final OnlineLibraryProvider catalogue = catalogueOf(source);
		final CountDownLatch applyDownloaded = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		holdTheInstallationAfterItsDownload(applyDownloaded, release);
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			final Future<URI> apply = executor.submit(() -> LibraryManager.INSTANCE.getLibraryURI(project, TEST02,
					new Version(V1_1_0), new NullProgressMonitor()));
			assertTrue(applyDownloaded.await(10, TimeUnit.SECONDS), "the installation downloaded the archive"); //$NON-NLS-1$
			final Future<IStatus> refresh = executor.submit(() -> catalogue.refresh(monitor, true));
			assertFalse(source.downloadEntered.await(300, TimeUnit.MILLISECONDS), "the catalogue waits"); //$NON-NLS-1$

			monitor.setCanceled(true);

			final ExecutionException exception = assertThrows(ExecutionException.class,
					() -> refresh.get(2, TimeUnit.SECONDS));
			assertInstanceOf(OperationCanceledException.class, exception.getCause());
			release.countDown();
			assertNotNull(apply.get(10, TimeUnit.SECONDS), "the installation is not affected"); //$NON-NLS-1$
			assertEquals(0, source.downloads.get(), "the catalogue downloaded nothing"); //$NON-NLS-1$
		} finally {
			release.countDown();
			executor.shutdownNow();
		}
	}

	@Test
	void theInstallationGetsTheArchiveLockWhenTheCatalogueIsCancelled() throws Exception {
		// the wizard cancels its catalogue lookup before it applies the changes, and
		// does not wait for it: the lookup has to leave the lock without any help, and
		// not take it again for the next version of the library
		final SharedFileSource source = new SharedFileSource(true, V1_1_0, V1_0_0);
		enableArchiveFallback();
		final OnlineLibraryProvider catalogue = catalogueOf(source);
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			final Future<IStatus> refresh = executor.submit(() -> catalogue.refresh(monitor, true));
			assertTrue(source.downloadEntered.await(10, TimeUnit.SECONDS), "the catalogue holds the lock"); //$NON-NLS-1$
			final Future<URI> apply = executor.submit(() -> LibraryManager.INSTANCE.getLibraryURI(project, TEST02,
					new Version(V1_1_0), new NullProgressMonitor()));
			assertThrows(TimeoutException.class, () -> apply.get(300, TimeUnit.MILLISECONDS));

			monitor.setCanceled(true);

			final ExecutionException exception = assertThrows(ExecutionException.class,
					() -> refresh.get(2, TimeUnit.SECONDS));
			assertInstanceOf(OperationCanceledException.class, exception.getCause());
			assertNotNull(apply.get(2, TimeUnit.SECONDS), "the installation gets the lock"); //$NON-NLS-1$
			assertEquals(1, source.downloads.get(), "the catalogue does not go on with the next version"); //$NON-NLS-1$
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	void installsAVersionThatTheCatalogueOffersFromItsArchive() throws Exception {
		final SharedFileSource source = enableArchiveFallback();
		final OnlineLibraryProvider catalogue = catalogueOf(source);

		final IStatus status = catalogue.refresh(new NullProgressMonitor(), true);

		assertTrue(status.getSeverity() < IStatus.WARNING, status::toString);
		assertEquals(Set.of(CATALOGUE_DEPENDENCY),
				catalogue.getLibrary(TEST02, new Version(V1_1_0)).orElseThrow().dependencies().keySet());
		assertEquals(1, source.downloads.get());
		assertFalse(Files.exists(sharedArchive(TEST02, new Version(V1_1_0))), "the archive is not kept"); //$NON-NLS-1$

		// the archive is downloaded again for the installation
		final URI uri = LibraryManager.INSTANCE.getLibraryURI(project, TEST02, new Version(V1_1_0),
				new NullProgressMonitor());

		assertEquals(URI.create(LIB_LOC + TEST02_ARCHIVE), uri);
		assertEquals(List.of(new Version(V1_1_0)), LibraryTestFixtures.getExtractedVersions(TEST02));
	}

	private static SharedFileSource enableArchiveFallback() throws Exception {
		final org.osgi.service.prefs.Preferences preferences = InstanceScope.INSTANCE
				.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
		preferences.putBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, true);
		preferences.flush();
		return new SharedFileSource();
	}

	private static OnlineLibraryProvider catalogueOf(final SharedFileSource source) {
		return new OnlineLibraryProviderManifestTest.ArchiveReadingProvider(
				new LibraryPackageDownloaderProvider(List.of(new MockDownloaderProvider(List.of(source)))));
	}

	/**
	 * Lets the installation download its archive to the file of the download
	 * folder, as a source does, and wait for the release before it extracts it.
	 */
	private static void holdTheInstallationAfterItsDownload(final CountDownLatch downloaded,
			final CountDownLatch release) {
		MockDownloader.onArchive(MOCK_SOURCE, (name, version, archive) -> {
			final Path target = sharedArchive(name, version);
			Files.createDirectories(target.getParent());
			Files.copy(archive, target, StandardCopyOption.REPLACE_EXISTING);
			downloaded.countDown();
			release.await(10, TimeUnit.SECONDS);
			return target;
		});
	}

	/** the file a library source downloads the archive of a version to */
	private static Path sharedArchive(final String symbolicName, final Version version) {
		final String folder = symbolicName + "-" + version; //$NON-NLS-1$
		return LibraryTestFixtures.getDownloadFolder().resolve(folder).resolve(folder + ".zip"); //$NON-NLS-1$
	}

	private static Path installedManifest(final String folder) {
		return Paths.get(ResourcesPlugin.getWorkspace().getRoot().getLocation().toOSString())
				.resolve(LibraryManager.EXTRACTED_LIB_DIRECTORY).resolve(folder).resolve(LibraryManager.MANIFEST);
	}

	/**
	 * A source that offers test02 1.1.0 without a manifest and downloads an archive
	 * of it that differs from the one of the {@link MockDownloader}.
	 */
	private static class SharedFileSource extends MockEndpoint {
		/** counted down once the archive is in the download folder */
		final CountDownLatch downloadEntered = new CountDownLatch(1);
		final AtomicInteger downloads = new AtomicInteger();

		/** the download waits until the progress monitor is cancelled */
		private final boolean blocking;

		SharedFileSource() {
			this(false, V1_1_0);
		}

		SharedFileSource(final boolean blocking, final String... versions) {
			super("Catalogue source", Map.of(TEST02, List.of(versions))); //$NON-NLS-1$
			this.blocking = blocking;
		}

		@Override
		public DownloadResult<Path> downloadLibrary(final String symbolicName, final VersionRange range,
				final Version preferredVersion, final IProgressMonitor monitor) throws OperationCanceledException {
			downloads.incrementAndGet();
			if (blocking) {
				downloadEntered.countDown();
				waitForCancel(monitor);
			}
			final Path target = sharedArchive(symbolicName, preferredVersion);
			final String folder = symbolicName + "-" + preferredVersion + "/"; //$NON-NLS-1$ //$NON-NLS-2$
			final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
				zip.putNextEntry(new ZipEntry(folder + "typelib/")); //$NON-NLS-1$
				zip.closeEntry();
				zip.putNextEntry(new ZipEntry(folder + LibraryManager.MANIFEST));
				zip.write(manifest(symbolicName, preferredVersion).getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			try {
				Files.createDirectories(target.getParent());
				Files.write(target, bytes.toByteArray());
			} catch (final IOException e) {
				return new DownloadResult<>(DownloadResult.Status.ERROR, e.getMessage());
			}
			downloadEntered.countDown();
			return new DownloadResult<>(target);
		}

		private static void waitForCancel(final IProgressMonitor monitor) {
			try {
				while (!monitor.isCanceled()) {
					Thread.sleep(10);
				}
			} catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			throw new OperationCanceledException();
		}

		private static String manifest(final String symbolicName, final Version version) {
			return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Manifest Scope=\"Library\"><Dependencies>" //$NON-NLS-1$
					+ "<Required SymbolicName=\"" + CATALOGUE_DEPENDENCY //$NON-NLS-1$
					+ "\" Version=\"[1.0.0-2.0.0)\"/></Dependencies>" //$NON-NLS-1$
					+ "<Product Name=\"Test Lib\" SymbolicName=\"" + symbolicName + "\" Comment=\"Test Library\">" //$NON-NLS-1$ //$NON-NLS-2$
					+ "<VersionInfo Version=\"" + version + "\" Author=\"Eclipse 4diac\" Date=\"2024-08-01\"/>" //$NON-NLS-1$ //$NON-NLS-2$
					+ "</Product></Manifest>"; //$NON-NLS-1$
		}

		@Override
		public DownloadResult<Path> downloadManifest(final String symbolicName, final Version version,
				final IProgressMonitor monitor) throws OperationCanceledException {
			return new DownloadResult<>(DownloadResult.Status.NOT_FOUND, "404 Not Found"); //$NON-NLS-1$
		}
	}

	private void buildProject() throws Exception {
		project.build(IncrementalProjectBuilder.FULL_BUILD, new NullProgressMonitor());
		LibraryTestFixtures.waitForBuild();
	}

	private IMarker[] findManifestMarkers() throws CoreException {
		return project.getFile(LibraryManager.MANIFEST).findMarkers(FordiacErrorMarker.LIBRARY_MARKER, false,
				IResource.DEPTH_ZERO);
	}

	private static String describe(final IMarker[] markers) {
		return Stream.of(markers).map(marker -> marker.getAttribute(IMarker.MESSAGE, "")) //$NON-NLS-1$
				.collect(Collectors.joining("; ")); //$NON-NLS-1$
	}
}
