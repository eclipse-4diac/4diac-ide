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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.fordiac.ide.library.LibraryChange;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryMarkerFactory;
import org.eclipse.fordiac.ide.library.LibraryRecord;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.systemmanagement.ProjectCreator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Version;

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
	private static final String TEST06 = "test06"; //$NON-NLS-1$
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
				() -> LibraryTestFixtures.resetProject(project), LibraryTestFixtures::removeFixtureLibraries);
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
