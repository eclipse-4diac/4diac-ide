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
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.fordiac.ide.library.LibraryManager;
import org.eclipse.fordiac.ide.library.LibraryMarkerFactory;
import org.eclipse.fordiac.ide.library.preferences.LibraryPreferenceConstants;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.systemmanagement.ProjectCreator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.osgi.framework.Version;

/**
 * Libraries that require themselves or each other are reported as errors and
 * are not linked, and the resolution ends also if the versions of libraries
 * select each other without end. The libraries of every test are created by the
 * test, with names of their own, as a table of what each version requires.
 */
class LibraryDependencyCycleTest {
	private static final String PROJECT = "cycleproject"; //$NON-NLS-1$
	private static final String V1 = "1.0.0"; //$NON-NLS-1$
	private static final String V2 = "2.0.0"; //$NON-NLS-1$
	private static final String ANY = "[1.0.0-3.0.0)"; //$NON-NLS-1$
	private static final String UNSTABLE_MESSAGE = "The versions of the libraries "; //$NON-NLS-1$
	private static final String UNSTABLE_END = " could not be resolved consistently because their requirements depend on each other."; //$NON-NLS-1$
	private static final String STOPPED_MESSAGE = "The library dependencies were not resolved"; //$NON-NLS-1$
	private static final String STOPPED_END = ": the resolution was stopped to limit its memory before it found a result or a state it had before. The linked libraries were not changed."; //$NON-NLS-1$
	private static final Pattern CYCLE_MESSAGE = Pattern
			.compile("Cyclic library dependency: (.+? -> .+?)(?:\\. Also involved: (.+))?\\."); //$NON-NLS-1$
	private static final Pattern SELF_MESSAGE = Pattern.compile("Library (\\S+) \\S+ requires itself \\(.+\\)\\."); //$NON-NLS-1$
	private static final Pattern UNSTABLE_ENTRY = Pattern
			.compile("(\\S+) (\\d+\\.\\d+\\.\\d+(?:/\\d+\\.\\d+\\.\\d+)*)"); //$NON-NLS-1$
	private static final long BUILD_TIMEOUT_SECONDS = 45;
	private static final String HISTORY_LIMIT_PROPERTY = "org.eclipse.fordiac.ide.library.resolutionHistoryLimit"; //$NON-NLS-1$

	private static boolean previousAutoBuilding = true;
	private static boolean previousMockDownloaderActive;

	private IProject project;

	@BeforeAll
	@Timeout(120)
	static void setupBeforeClass() throws Exception {
		// the build of the test is started explicitly
		previousAutoBuilding = LibraryTestFixtures.setAutoBuilding(false);
		previousMockDownloaderActive = LibraryTestFixtures.isMockDownloaderActive();
		// dependencies are resolved from the libraries of the tests only
		LibraryTestFixtures.setMockDownloaderActive(false);
		final IProject proj = ProjectCreator
				.of(PROJECT, ResourcesPlugin.getWorkspace().getRoot().getLocation().append(PROJECT))
				.create(new NullProgressMonitor());
		proj.refreshLocal(IResource.DEPTH_INFINITE, null);
	}

	@AfterAll
	@Timeout(120)
	static void cleanupAfterClass() throws Exception {
		// every step runs, so that a failing step does not leave the state of other
		// tests changed
		assertAll("restore the test state", LibraryTestFixtures::waitForBuild, //$NON-NLS-1$
				() -> LibraryTestFixtures.deleteProject(PROJECT), LibraryTestFixtures::removeFixtureLibraries,
				() -> LibraryTestFixtures.setMockDownloaderActive(previousMockDownloaderActive),
				() -> LibraryTestFixtures.setAutoBuilding(previousAutoBuilding),
				() -> assertFalse(LibraryTestFixtures.hasFixtureLibraries()));
	}

	@BeforeEach
	void setupBeforeEach() {
		project = ResourcesPlugin.getWorkspace().getRoot().getProject(PROJECT);
	}

	@AfterEach
	void cleanupAfterEach() throws Exception {
		LibraryTestFixtures.resetProject(project);
		// a project level marker of one test must not be seen by the next test
		project.deleteMarkers(FordiacErrorMarker.LIBRARY_MARKER, true, IResource.DEPTH_INFINITE);
	}

	@Test
	@Timeout(60)
	void testCompatibleCycleIsReported() throws Exception {
		LibraryTestFixtures.createLibrary("cyc1a", V1, "cyc1b " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc1b", V1, "cyc1a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc1ok", V1); //$NON-NLS-1$

		requireAndBuild("cyc1a", V1, "cyc1ok", V1); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of("Cyclic library dependency: cyc1a 1.0.0 -> cyc1b 1.0.0 -> cyc1a 1.0.0."), errors()); //$NON-NLS-1$
		// the marker refers to the library like the other markers of dependencies
		assertEquals(List.of("cyc1a"), //$NON-NLS-1$
				Arrays.stream(project.getFile(LibraryManager.MANIFEST).findMarkers(FordiacErrorMarker.LIBRARY_MARKER,
						true, IResource.DEPTH_ZERO))
						.map(marker -> marker.getAttribute(LibraryMarkerFactory.MARKER_ATTRIBUTE, "")) //$NON-NLS-1$
						.toList());
		assertNotLinked("cyc1a", "cyc1b"); //$NON-NLS-1$ //$NON-NLS-2$
		// a library that is not part of the cycle is still linked
		assertLinked("cyc1ok", V1); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testLibraryRequiringItselfIsReported() throws Exception {
		// the version that the library requires is not the version of the project
		LibraryTestFixtures.createLibrary("cyc2", V1, "cyc2 " + V2); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc2", V1); //$NON-NLS-1$

		assertEquals(List.of("Library cyc2 1.0.0 requires itself (version 2.0.0)."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc2"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testLibraryRequiringItselfInItsOwnVersionIsReported() throws Exception {
		LibraryTestFixtures.createLibrary("cyc3", V1, "cyc3 " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc3", V1); //$NON-NLS-1$

		assertEquals(List.of("Library cyc3 1.0.0 requires itself (version 1.0.0)."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc3"); //$NON-NLS-1$
	}

	@Test
	@Timeout(120)
	void testCyclicLibraryIsNotLoadedByTheForceLoadPreference() throws Exception {
		LibraryTestFixtures.createLibrary("cyc4", V1, "cyc4 " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		final var preferences = InstanceScope.INSTANCE.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
		final String previous = preferences.get(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, null);
		preferences.putBoolean(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, true);
		try {
			requireAndBuild("cyc4", V1); //$NON-NLS-1$
			// a second build ends with the same result
			build();
		} finally {
			if (previous == null) {
				preferences.remove(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES);
			} else {
				preferences.put(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, previous);
			}
		}

		assertEquals(List.of("Library cyc4 1.0.0 requires itself (version 2.0.0)."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc4"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testCycleOfThreeLibrariesIsReported() throws Exception {
		LibraryTestFixtures.createLibrary("cyc5p", V1, "cyc5q " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc5q", V1, "cyc5r " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc5r", V1, "cyc5p " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc5q", V1); //$NON-NLS-1$

		// the cycle starts with the smallest name, whichever library the project
		// requires
		assertEquals(List.of("Cyclic library dependency: cyc5p 1.0.0 -> cyc5q 1.0.0 -> cyc5r 1.0.0 -> cyc5p 1.0.0."), //$NON-NLS-1$
				errors());
		assertNotLinked("cyc5p", "cyc5q", "cyc5r"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(60)
	void testEveryLibraryOfOverlappingCyclesIsNamed() throws Exception {
		// a requires b and c, both require d, d requires a: one closing requirement,
		// two ways around
		LibraryTestFixtures.createLibrary("cyc6a", V1, "cyc6b " + V1, "cyc6c " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc6b", V1, "cyc6d " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc6c", V1, "cyc6d " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc6d", V1, "cyc6a " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc6a", V1); //$NON-NLS-1$

		assertEquals(List.of(
				"Cyclic library dependency: cyc6a 1.0.0 -> cyc6b 1.0.0 -> cyc6d 1.0.0 -> cyc6a 1.0.0. Also involved: cyc6c."), //$NON-NLS-1$
				errors());
		assertNotLinked("cyc6a", "cyc6b", "cyc6c", "cyc6d"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	@Timeout(60)
	void testVersionsThatSelectEachOtherAreReportedAndOtherLibrariesAreLinked() throws Exception {
		// a 2.0.0 requires b 2.0.0, which requires a 1.0.0, which requires b 1.0.0,
		// which requires a 2.0.0
		LibraryTestFixtures.createLibrary("cyc7a", V1, "cyc7b " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc7a", V2, "cyc7b " + V2, "cyc7x " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc7b", V1, "cyc7a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc7b", V2, "cyc7a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		// x has no requirements, the project requires it, and a 2.0.0 narrows its range
		// to 1.0.0 again and again
		LibraryTestFixtures.createLibrary("cyc7x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc7x", V2); //$NON-NLS-1$

		requireAndBuild("cyc7a", ANY, "cyc7b", ANY, "cyc7x", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertEquals(List.of(
				"The versions of the libraries cyc7a 1.0.0/2.0.0, cyc7b 1.0.0/2.0.0 could not be resolved consistently because their requirements depend on each other."), //$NON-NLS-1$
				errors());
		assertNotLinked("cyc7a", "cyc7b"); //$NON-NLS-1$ //$NON-NLS-2$
		// a no longer narrows x, so x is linked in its newest version
		assertLinked("cyc7x", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testLibraryThatOnlyFollowsTheVersionsThatSelectEachOtherIsNotBlocked() throws Exception {
		// a and b select each other as in cyc7, but a 1.0.0 requires x 1.0.0 and x
		// 2.0.0 requires a in all versions:
		// x 2.0.0 is resolved only while a is 2.0.0, which does not require x, so that
		// x and a never require each
		// other at the same time, and x never narrows a
		LibraryTestFixtures.createLibrary("cyc37a", V1, "cyc37b " + V1, "cyc37x " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc37a", V2, "cyc37b " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc37b", V1, "cyc37a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc37b", V2, "cyc37a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc37x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc37x", V2, "cyc37a " + ANY); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc37a", ANY, "cyc37b", ANY, "cyc37x", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertUnstableOnly(errors(), "cyc37a", "cyc37b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNotLinked("cyc37a", "cyc37b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertLinked("cyc37x", V2); //$NON-NLS-1$
	}

	/**
	 * The libraries p0, p1 and p2 get the roles a, b and x in the order of
	 * {@code roles}, so that every order of the names, and with it every order of
	 * the visits, is covered. In each graph, two libraries select each other's
	 * versions and a third one only follows them: its requirements never change the
	 * range of another library, and the versions in which it and the others require
	 * each other are never resolved together over the whole period. Only the two
	 * are reported, the follower is linked in its newest version.
	 * <ul>
	 * <li>follows: as cyc7, a 1.0.0 requires x 1.0.0 and x 2.0.0 requires a in all
	 * versions (cyc37)</li>
	 * <li>narrowed: a and x select each other, x 1.0.0 requires b 1.0.0 and b 2.0.0
	 * requires x in all versions (cyc39)</li>
	 * <li>whileNewest: as follows, but a 2.0.0 requires x in all versions, so a
	 * 2.0.0 and x 2.0.0 require each other while a is 2.0.0</li>
	 * <li>whileOlder: as narrowed, but x 1.0.0 requires b in all versions, a 1.0.0
	 * requires b 1.0.0, so x 1.0.0 and b 2.0.0 require each other while a is
	 * 2.0.0</li>
	 * <li>requiresAlways: as follows, but x 1.0.0 requires a in all versions too,
	 * so x requires a in every version, while only a 1.0.0 requires x</li>
	 * <li>excludesNoVersion: a 2.0.0 requires x 1.0.0, x 1.0.0 requires a 1.0.0 and
	 * b 1.0.0, x 2.0.0 requires a 2.0.0, b 2.0.0 requires x in [1.0.0-3.0.0), the
	 * project requires all in [1.0.0-4.0.0): b narrows the range of x, but excludes
	 * none of its versions</li>
	 * </ul>
	 */
	@ParameterizedTest(name = "{0} {1}")
	@CsvSource({ "follows, 012", "follows, 021", "follows, 102", "follows, 120", "follows, 201", "follows, 210", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
			"narrowed, 012", "narrowed, 021", "narrowed, 102", "narrowed, 120", "narrowed, 201", "narrowed, 210", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
			"whileNewest, 012", "whileNewest, 021", "whileNewest, 102", "whileNewest, 120", "whileNewest, 201", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
			"whileNewest, 210", "whileOlder, 012", "whileOlder, 021", "whileOlder, 102", "whileOlder, 120", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
			"whileOlder, 201", "whileOlder, 210", "requiresAlways, 012", "requiresAlways, 021", "requiresAlways, 102", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
			"requiresAlways, 120", "requiresAlways, 201", "requiresAlways, 210", "excludesNoVersion, 012", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
			"excludesNoVersion, 021", "excludesNoVersion, 102", "excludesNoVersion, 120", "excludesNoVersion, 201", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
			"excludesNoVersion, 210" }) //$NON-NLS-1$
	@Timeout(60)
	void testLibraryThatOnlyFollowsTheVersionsThatSelectEachOtherIsNotBlockedInAnyOrder(final String graph,
			final String roles) throws Exception {
		final String prefix = "cyc40" + graph + roles; //$NON-NLS-1$
		final List<String> names = List.of(prefix + "p0", prefix + "p1", prefix + "p2"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final String a = names.get(roles.charAt(0) - '0');
		final String b = names.get(roles.charAt(1) - '0');
		final String x = names.get(roles.charAt(2) - '0');
		final String follower;
		final String other;
		switch (graph) {
		case "follows", "whileNewest", "requiresAlways" -> { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			LibraryTestFixtures.createLibrary(a, V1, b + " " + V1, x + " " + V1); //$NON-NLS-1$ //$NON-NLS-2$
			if (graph.equals("whileNewest")) { //$NON-NLS-1$
				LibraryTestFixtures.createLibrary(a, V2, b + " " + V2, x + " " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
			} else {
				LibraryTestFixtures.createLibrary(a, V2, b + " " + V2); //$NON-NLS-1$
			}
			LibraryTestFixtures.createLibrary(b, V1, a + " " + V2); //$NON-NLS-1$
			LibraryTestFixtures.createLibrary(b, V2, a + " " + V1); //$NON-NLS-1$
			if (graph.equals("requiresAlways")) { //$NON-NLS-1$
				LibraryTestFixtures.createLibrary(x, V1, a + " " + ANY); //$NON-NLS-1$
			} else {
				LibraryTestFixtures.createLibrary(x, V1);
			}
			LibraryTestFixtures.createLibrary(x, V2, a + " " + ANY); //$NON-NLS-1$
			follower = x;
			other = b;
		}
		case "excludesNoVersion" -> { //$NON-NLS-1$
			LibraryTestFixtures.createLibrary(a, V1);
			LibraryTestFixtures.createLibrary(a, V2, x + " " + V1); //$NON-NLS-1$
			LibraryTestFixtures.createLibrary(x, V1, a + " " + V1, b + " " + V1); //$NON-NLS-1$ //$NON-NLS-2$
			LibraryTestFixtures.createLibrary(x, V2, a + " " + V2); //$NON-NLS-1$
			LibraryTestFixtures.createLibrary(b, V1);
			LibraryTestFixtures.createLibrary(b, V2, x + " " + ANY); //$NON-NLS-1$
			follower = b;
			other = x;
		}
		default -> {
			LibraryTestFixtures.createLibrary(a, V2, x + " " + V1); //$NON-NLS-1$
			if (graph.equals("narrowed")) { //$NON-NLS-1$
				LibraryTestFixtures.createLibrary(a, V1, x + " " + V2); //$NON-NLS-1$
				LibraryTestFixtures.createLibrary(x, V1, a + " " + V1, b + " " + V1); //$NON-NLS-1$ //$NON-NLS-2$
			} else {
				LibraryTestFixtures.createLibrary(a, V1, x + " " + V2, b + " " + V1); //$NON-NLS-1$ //$NON-NLS-2$
				LibraryTestFixtures.createLibrary(x, V1, a + " " + V1, b + " " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
			}
			LibraryTestFixtures.createLibrary(x, V2, a + " " + V2); //$NON-NLS-1$
			LibraryTestFixtures.createLibrary(b, V1);
			LibraryTestFixtures.createLibrary(b, V2, x + " " + ANY); //$NON-NLS-1$
			follower = b;
			other = x;
		}
		}

		// in excludesNoVersion the project accepts a version 3.0.0 that does not exist,
		// so that b 2.0.0 narrows the
		// range of x without excluding a version of it
		final String range = graph.equals("excludesNoVersion") ? "[1.0.0-4.0.0)" : ANY; //$NON-NLS-1$ //$NON-NLS-2$
		requireAndBuild(names.get(0), range, names.get(1), range, names.get(2), range);

		assertUnstableOnly(errors(), Stream.of(a, other).sorted().toArray(String[]::new));
		assertNotLinked(a, other);
		assertLinked(follower, V2);
	}

	@Test
	@Timeout(60)
	void testVersionsThatSelectEachOtherAreReportedIfALibraryIsDownloadedDuringTheResolution() throws Exception {
		// as cyc7, but a 2.0.0 also requires test01, which only the downloader
		// provides: it is downloaded while
		// the versions select each other, so the registry of the libraries changes
		// during the resolution
		LibraryTestFixtures.createLibrary("cyc33a", V1, "cyc33b " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc33a", V2, "cyc33b " + V2, "cyc33x " + V1, "test01 " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		LibraryTestFixtures.createLibrary("cyc33b", V1, "cyc33a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc33b", V2, "cyc33a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc33x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc33x", V2); //$NON-NLS-1$
		assertEquals(List.of(), LibraryTestFixtures.getExtractedVersions("test01")); //$NON-NLS-1$

		final boolean previous = LibraryTestFixtures.setMockDownloaderActive(true);
		try {
			requireAndBuild("cyc33a", ANY, "cyc33b", ANY, "cyc33x", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		} finally {
			LibraryTestFixtures.setMockDownloaderActive(previous);
		}

		assertUnstableOnly(errors(), "cyc33a", "cyc33b"); //$NON-NLS-1$ //$NON-NLS-2$
		// test01 was downloaded by the resolution, and it is not linked because only a
		// 2.0.0 requires it
		assertEquals(List.of(V1),
				LibraryTestFixtures.getExtractedVersions("test01").stream().map(Object::toString).toList()); //$NON-NLS-1$
		assertNotLinked("cyc33a", "cyc33b", "test01"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertLinked("cyc33x", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testConflictInsideACycleIsReported() throws Exception {
		LibraryTestFixtures.createLibrary("cyc8a", V1, "cyc8b [1.0.0-9.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc8b", V1, "cyc8a [2.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc8a", V1); //$NON-NLS-1$

		// the requirements of the two libraries exclude each other: the range of a is
		// empty
		assertEquals(List.of(UNSTABLE_MESSAGE + "cyc8a 1.0.0, cyc8b 1.0.0" + UNSTABLE_END), withoutConflicts(errors())); //$NON-NLS-1$
		assertConflict("cyc8a", "Project: 1.0.0", "cyc8b: [2.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertNotLinked("cyc8a", "cyc8b"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testLibraryThatTheProjectRequiresIsNotBlockedWithALibraryOfAConflict() throws Exception {
		// a 3.0.0 requires b, which requires a in versions that exclude 3.0.0: a
		// conflict that never settles.
		// x has no requirements, the project requires it, and a narrows it again and
		// again
		LibraryTestFixtures.createLibrary("cyc15a", "3.0.0", "cyc15b [1.0.0-2.0.0)", "cyc15x " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		LibraryTestFixtures.createLibrary("cyc15b", V1, "cyc15a [1.0.0-2.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc15x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc15x", V2); //$NON-NLS-1$

		requireAndBuild("cyc15a", "[3.0.0-4.0.0)", "cyc15x", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertUnstableOnly(withoutConflicts(errors()), "cyc15a", "cyc15b"); //$NON-NLS-1$ //$NON-NLS-2$
		// the conflict is reported as well, with the requirements that exclude each
		// other
		assertConflict("cyc15a", "Project: [3.0.0-4.0.0)", "cyc15b: [1.0.0-2.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertNotLinked("cyc15a", "cyc15b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertLinked("cyc15x", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testBlockedLibrariesDoNotDependOnTheOrderOfTheRequirementsOfTheProject() throws Exception {
		createOscillation("cyc16"); //$NON-NLS-1$

		requireAndBuild("cyc16a", ANY, "cyc16x", ANY); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of(UNSTABLE_MESSAGE + "cyc16a 1.0.0/2.0.0, cyc16b 1.0.0" + UNSTABLE_END), errors()); //$NON-NLS-1$
		assertOscillationOnly("cyc16"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testBlockedLibrariesDoNotDependOnTheOrderOfTheRequirementsOfTheProjectReversed() throws Exception {
		// x is required first: its name sorts before the name of a
		createOscillation("cyc17b", "cyc17c", "cyc17a"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		requireAndBuild("cyc17a", ANY, "cyc17b", ANY); //$NON-NLS-1$ //$NON-NLS-2$

		assertOscillationOnly("cyc17b", "cyc17c", "cyc17a"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(60)
	void testLibraryOnACycleWithTheVersionsThatSelectEachOtherIsNamed() throws Exception {
		// a and b select each other as in cyc7; y requires a and is required by both
		// versions of a: a cycle of
		// a and y that does not change while the versions of a and b do
		LibraryTestFixtures.createLibrary("cyc18a", V1, "cyc18b " + V1, "cyc18y " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc18a", V2, "cyc18b " + V2, "cyc18y " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc18b", V1, "cyc18a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc18b", V2, "cyc18a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc18y", V1, "cyc18a " + ANY); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc18a", ANY, "cyc18b", ANY, "cyc18y", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertUnstableOnly(errors(), "cyc18a", "cyc18b", "cyc18y"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertNotLinked("cyc18a", "cyc18b", "cyc18y"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(60)
	void testCycleBesideAnUnstableLibrariesIsReportedSeparately() throws Exception {
		// a and r select each other, z and y require each other and z is required by
		// the project in both versions
		LibraryTestFixtures.createLibrary("cyc19a", V1, "cyc19r " + V1, "cyc19z " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc19a", V2, "cyc19r " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc19r", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc19r", V2, "cyc19a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc19z", V1, "cyc19y " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc19z", V2, "cyc19y " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc19y", V1, "cyc19z " + ANY); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc19r", ANY, "cyc19a", ANY, "cyc19z", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final List<String> errors = errors();
		assertEquals(2, errors.size(), errors::toString);
		assertUnstableReported(errors, "cyc19a", "cyc19r"); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(
				errors.stream()
						.anyMatch(message -> message.startsWith("Cyclic library dependency: cyc19y 1.0.0 -> cyc19z ")), //$NON-NLS-1$
				errors::toString);
		assertNotLinked("cyc19a", "cyc19r", "cyc19y", "cyc19z"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
	}

	@Test
	@Timeout(60)
	void testCycleThatTheRequirementsOfAnotherCycleCauseIsNotReported() throws Exception {
		// a and b require each other and narrow x to 1.0.0; x 1.0.0 requires c, which
		// accepts both versions of x.
		// Without a and b, x is 2.0.0, which requires nothing: the cycle of x and c is
		// a consequence of the first
		LibraryTestFixtures.createLibrary("cyc20a", V1, "cyc20b " + V1, "cyc20x " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc20b", V1, "cyc20a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc20x", V1, "cyc20c " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc20x", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc20c", V1, "cyc20x " + ANY); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc20a", V1, "cyc20x", ANY); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of("Cyclic library dependency: cyc20a 1.0.0 -> cyc20b 1.0.0 -> cyc20a 1.0.0."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc20a", "cyc20b", "cyc20c"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertLinked("cyc20x", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testLibraryWithTheNameOfTheProjectCauseKeepsTheRequirementOfTheProject() throws Exception {
		// a 2.0.0 requires the library "Project", which requires z; b narrows a to
		// 1.0.0, so that "Project" is
		// not needed any more. The project requires z itself: that requirement stays
		LibraryTestFixtures.createLibrary("cyc21a", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc21a", V2, "Project " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("Project", V1, "cyc21z " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc21b", V1, "cyc21a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc21z", V1); //$NON-NLS-1$

		requireAndBuild("cyc21a", ANY, "cyc21b", V1, "cyc21z", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertEquals(List.of(), errors());
		assertLinked("cyc21z", V1); //$NON-NLS-1$
		assertLinked("cyc21a", V1); //$NON-NLS-1$
		assertNotLinked("Project"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testRequirementThatTheLibraryNamedLikeTheProjectCauseDropsIsRemoved() throws Exception {
		// "Project" 2.0.0 requires z, t narrows "Project" to 1.0.0, which requires
		// nothing. The project itself does
		// not require z, so z is not needed any more
		LibraryTestFixtures.createLibrary("Project", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("Project", V2, "cyc34z " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc34t", V1, "Project " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc34z", V1); //$NON-NLS-1$

		requireAndBuild("Project", ANY, "cyc34t", V1); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of(), errors());
		assertLinked("Project", V1); //$NON-NLS-1$
		assertLinked("cyc34t", V1); //$NON-NLS-1$
		assertNotLinked("cyc34z"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testRangeOfTheProjectIsRestoredWhenTheLibraryNamedLikeTheProjectCauseDropsTheRequirement() throws Exception {
		// as cyc34, but the project requires z in all versions: the range of the
		// project applies again, not the
		// range of the version of "Project" that is not resolved any more
		LibraryTestFixtures.createLibrary("Project", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("Project", V2, "cyc35z " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc35t", V1, "Project " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc35z", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc35z", V2); //$NON-NLS-1$

		requireAndBuild("Project", ANY, "cyc35t", V1, "cyc35z", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertEquals(List.of(), errors());
		assertLinked("Project", V1); //$NON-NLS-1$
		assertLinked("cyc35t", V1); //$NON-NLS-1$
		assertLinked("cyc35z", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testRangeThatTheLibraryNamedLikeTheProjectCauseDropsDoesNotNarrowAnotherRequirement() throws Exception {
		// as cyc34, but u requires z in all versions: z is still needed, in the range
		// of u, not in the range of the
		// version of "Project" that is not resolved any more
		LibraryTestFixtures.createLibrary("Project", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("Project", V2, "cyc38z " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc38t", V1, "Project " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc38u", V1, "cyc38z " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc38z", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc38z", V2); //$NON-NLS-1$

		requireAndBuild("Project", ANY, "cyc38t", V1, "cyc38u", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertEquals(List.of(), errors());
		assertLinked("Project", V1); //$NON-NLS-1$
		assertLinked("cyc38z", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testCycleWithTheLibraryNamedLikeTheProjectCauseThatIsNotNeededAnyMoreIsNotReported() throws Exception {
		// a 2.0.0 requires "Project", which requires q, and q requires "Project"; b
		// narrows a to 1.0.0, so that
		// "Project" and q are not needed any more, although q requires "Project" with
		// the cause of the project
		LibraryTestFixtures.createLibrary("cyc36a", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc36a", V2, "Project " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("Project", V1, "cyc36q " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc36q", V1, "Project " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc36b", V1, "cyc36a " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc36a", ANY, "cyc36b", V1); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of(), errors());
		assertLinked("cyc36a", V1); //$NON-NLS-1$
		assertLinked("cyc36b", V1); //$NON-NLS-1$
		assertNotLinked("Project", "cyc36q"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testRangeThatADroppedDependencyIsStillNeededForIsResolvedAgain() throws Exception {
		// x 2.0.0 requires y 1.x, w narrows x to 1.0.0: y is still required by the
		// project, in all versions,
		// so that it ends in 2.0.0 and its requirement z is not needed any more
		LibraryTestFixtures.createLibrary("cyc22x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc22x", V2, "cyc22y [1.0.0-2.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc22w", V1, "cyc22x " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc22y", V1, "cyc22z " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc22y", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc22z", V1); //$NON-NLS-1$

		requireAndBuild("cyc22x", ANY, "cyc22w", V1, "cyc22y", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertEquals(List.of(), errors());
		assertLinked("cyc22x", V1); //$NON-NLS-1$
		assertLinked("cyc22y", V2); //$NON-NLS-1$
		assertNotLinked("cyc22z"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testBlockedLibraryWithAnEmptyRangeIsNotForceLoaded() throws Exception {
		// as cyc8, but the project requires a in an exact version and loads such
		// requirements by force
		LibraryTestFixtures.createLibrary("cyc23a", V1, "cyc23b [1.0.0-9.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc23b", V1, "cyc23a [2.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		final var preferences = InstanceScope.INSTANCE.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);
		final String previous = preferences.get(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, null);
		preferences.putBoolean(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, true);
		try {
			requireAndBuild("cyc23a", V1); //$NON-NLS-1$
		} finally {
			if (previous == null) {
				preferences.remove(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES);
			} else {
				preferences.put(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, previous);
			}
		}

		assertUnstableOnly(withoutConflicts(errors()), "cyc23a", "cyc23b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertConflict("cyc23a", "Project: 1.0.0", "cyc23b: [2.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertNotLinked("cyc23a", "cyc23b"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testTwoUnstableGroupsAreReportedSeparately() throws Exception {
		createOscillation("cyc24"); //$NON-NLS-1$
		createOscillation("cyc25"); //$NON-NLS-1$

		requireAndBuild("cyc24a", ANY, "cyc24x", ANY, "cyc25a", ANY, "cyc25x", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

		final List<String> errors = errors();
		assertEquals(2, errors.size(), errors::toString);
		assertUnstableReported(errors, "cyc24a", "cyc24b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertUnstableReported(errors, "cyc25a", "cyc25b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNotLinked("cyc24a", "cyc24b", "cyc25a", "cyc25b"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		assertLinked("cyc24x", V2); //$NON-NLS-1$
		assertLinked("cyc25x", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testResolutionEndsIfEveryRoundRemovesUnneededLibraries() throws Exception {
		// found with random graphs: n2 3.0.0 requires n1 1.0.0, which narrows n2 to an
		// empty range; the libraries
		// that n2 and n1 required lose their causes and the libraries that need them
		// are visited again, round after round
		final String p = "cyc27n"; //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "0", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "0", V2, p + "2 [1.0.0-4.0.0)", p + "1 " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "1", V1, p + "0 [1.0.0-4.0.0)", p + "2 " + V2); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "1", V2, p + "5 [1.0.0-4.0.0)", p + "6 [1.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "1", "3.0.0", p + "4 [1.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "2", V1, p + "5 3.0.0", p + "6 [1.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "2", V2, p + "4 [2.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "2", "3.0.0", p + "1 " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "4", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "4", V2, p + "2 3.0.0"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "4", "3.0.0"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "5", V1, p + "6 " + V1, p + "2 " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "5", V2, p + "5 " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "6", V1, p + "2 [1.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild(p + "4", ANY); //$NON-NLS-1$

		// the build ends (it is cancelled otherwise) and reports what it cannot resolve
		assertFalse(errors().isEmpty());
		assertReportedLibrariesNotLinked();
	}

	@Test
	@Timeout(60)
	void testResolutionEndsIfALibraryRequiresALibraryThatRequiresTheProjectLibraryAgain() throws Exception {
		// found with random graphs: the project requires n4 1.0.0, which requires n0,
		// which requires n4 2.0.0
		final String p = "cyc28n"; //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "4", V1, p + "0 [2.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "5", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "5", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "5", "3.0.0", p + "3 [1.0.0-2.0.0]"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "0", V1, p + "1 [1.0.0-4.0.0)", p + "4 [1.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "0", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "0", "3.0.0", p + "4 2.0.0", p + "2 [2.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		LibraryTestFixtures.createLibrary(p + "1", V1, p + "1 [1.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "1", V2, p + "1 " + V2, p + "3 [2.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary(p + "2", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "2", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(p + "2", "3.0.0", p + "1 [1.0.0-3.0.0)", p + "4 [2.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		LibraryTestFixtures.createLibrary(p + "3", V1, p + "0 [1.0.0-2.0.0]"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(p + "3", V2, p + "2 [2.0.0-4.0.0)", p + "4 [1.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		requireAndBuild(p + "4", V1); //$NON-NLS-1$

		assertFalse(errors().isEmpty());
		assertReportedLibrariesNotLinked();
	}

	@Test
	@Timeout(60)
	void testCycleUpstreamOfAnUnstableGroupDoesNotBlockLibrariesOutsideOfIt() throws Exception {
		// as cyc18 without y, and u and w require each other: u requires a, so the
		// cycle of u and w is upstream
		// of the versions that select each other, but never changes. x does not belong
		// to either of them
		createOscillation("cyc29"); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc29u", V1, "cyc29w " + V1, "cyc29a " + ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc29w", V1, "cyc29u " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc29a", ANY, "cyc29x", ANY, "cyc29u", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final List<String> errors = errors();
		assertEquals(2, errors.size(), errors::toString);
		assertUnstableReported(errors, "cyc29a", "cyc29b"); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(errors.contains("Cyclic library dependency: cyc29u 1.0.0 -> cyc29w 1.0.0 -> cyc29u 1.0.0."), //$NON-NLS-1$
				errors::toString);
		assertNotLinked("cyc29a", "cyc29b", "cyc29u", "cyc29w"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		assertLinked("cyc29x", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testUnstableLibrariesAreFoundIfTheirRequirementsCloseTheCycleOnlyInDifferentVersions() throws Exception {
		// the project requires b, x and a in this order (sorted by name)
		createCrossOscillation("cyc31r", "cyc31p", "cyc31q"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		requireAndBuild("cyc31p", ANY, "cyc31q", ANY, "cyc31r", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertOscillationOnly("cyc31r", "cyc31p", "cyc31q"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(60)
	void testUnstableLibrariesAreFoundIfTheirRequirementsCloseTheCycleOnlyInDifferentVersionsReversed()
			throws Exception {
		// the project requires x, b and a in this order (sorted by name)
		createCrossOscillation("cyc32r", "cyc32q", "cyc32p"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		requireAndBuild("cyc32p", ANY, "cyc32q", ANY, "cyc32r", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertOscillationOnly("cyc32r", "cyc32q", "cyc32p"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(60)
	void testCycleIsShownEvenIfTheFirstLibraryRequiresItselfToo() throws Exception {
		LibraryTestFixtures.createLibrary("cyc30a", V1, "cyc30a " + V1, "cyc30b " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc30b", V1, "cyc30a " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc30a", V1); //$NON-NLS-1$

		assertEquals(List.of("Cyclic library dependency: cyc30a 1.0.0 -> cyc30b 1.0.0 -> cyc30a 1.0.0."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc30a", "cyc30b"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testSelfRequirementWithARangeNamesTheRange() throws Exception {
		LibraryTestFixtures.createLibrary("cyc26", V1, "cyc26 " + ANY); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc26", V1); //$NON-NLS-1$

		assertEquals(List.of("Library cyc26 1.0.0 requires itself (version [1.0.0-3.0.0))."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc26"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testDependencyThatANewVersionDoesNotRequireIsNotLinked() throws Exception {
		// x 2.0.0 requires y, which requires z; w requires x 1.0.0, so that x ends in
		// 1.0.0 without requirements
		LibraryTestFixtures.createLibrary("cyc9x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc9x", V2, "cyc9y " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc9y", V1, "cyc9z " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc9z", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc9w", V1, "cyc9x " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc9x", ANY, "cyc9w", V1); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of(), errors());
		assertLinked("cyc9x", V1); //$NON-NLS-1$
		assertLinked("cyc9w", V1); //$NON-NLS-1$
		assertNotLinked("cyc9y", "cyc9z"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testCycleThatIsNotNeededAnyMoreIsNotReported() throws Exception {
		// x 2.0.0 leads into a cycle of n1 and n2, which requires z 1.0.0; y narrows x
		// to 1.0.0, so the cycle
		// is not needed and must not narrow z, which the project requires in all
		// versions
		LibraryTestFixtures.createLibrary("cyc10x", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc10x", V2, "cyc10n1 " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc10y", V1, "cyc10x " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc10n1", V1, "cyc10n2 " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc10n2", V1, "cyc10n1 " + V1, "cyc10z " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc10z", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc10z", V2); //$NON-NLS-1$

		requireAndBuild("cyc10x", ANY, "cyc10y", V1, "cyc10z", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertEquals(List.of(), errors());
		assertLinked("cyc10x", V1); //$NON-NLS-1$
		assertLinked("cyc10z", V2); //$NON-NLS-1$
		assertNotLinked("cyc10n1", "cyc10n2"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testSelfRequirementOfAVersionThatIsNotResolvedIsNotReported() throws Exception {
		// s 2.0.0 requires itself, s 1.0.0 does not; t narrows s to 1.0.0 after s was
		// resolved to 2.0.0
		LibraryTestFixtures.createLibrary("cyc11s", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc11s", V2, "cyc11s " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc11t", V1, "cyc11s " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc11s", ANY, "cyc11t", V1); //$NON-NLS-1$ //$NON-NLS-2$

		assertEquals(List.of(), errors());
		assertLinked("cyc11s", V1); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testNoCycleIsReportedIfAnotherLibraryCannotBeResolved() throws Exception {
		// a 2.0.0 and b require each other, but t narrows a to 1.0.0 later: the missing
		// library m stops the
		// resolution before t is visited, so the cycle is not final
		LibraryTestFixtures.createLibrary("cyc12a", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc12a", V2, "cyc12b " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc12b", V1, "cyc12a [1.0.0-3.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc12t", V1, "cyc12a " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc12a", ANY, "cyc12b", V1, "cyc12m", V1, "cyc12t", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

		// the only error is the missing library
		final List<String> errors = errors();
		assertEquals(1, errors.size(), errors::toString);
		assertTrue(errors.get(0).startsWith("Library cyc12m Version: 1.0.0 not available"), errors::toString); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testLibraryRequiringItselfIsReportedIfAnotherLibraryCannotBeResolved() throws Exception {
		// the missing library z stops the resolution after s 1.0.0 was resolved, which
		// requires itself in a version
		// that does not exist: the cycles are not looked for, but the requirement of s
		// on itself is reported
		LibraryTestFixtures.createLibrary("cyc47s", V1, "cyc47s " + V2); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc47s", V1, "cyc47zmissing", V1); //$NON-NLS-1$ //$NON-NLS-2$

		final List<String> errors = errors();
		assertEquals(2, errors.size(), errors::toString);
		assertTrue(errors.contains("Library cyc47s 1.0.0 requires itself (version 2.0.0)."), errors::toString); //$NON-NLS-1$
		assertTrue(
				errors.stream()
						.anyMatch(error -> error.startsWith("Library cyc47zmissing Version: 1.0.0 not available")), //$NON-NLS-1$
				errors::toString);
		assertNotLinked("cyc47s"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testSelfRequirementOfAVersionThatALaterRequirementExcludesIsNotReportedIfAnotherLibraryCannotBeResolved()
			throws Exception {
		// a 2.0.0 requires itself, a 1.0.0 does not; b narrows a to 1.0.0. The project
		// requires a, b and the missing
		// library m sorted by name, so the queue is a, b, m: a is resolved to 2.0.0, b
		// queues a again behind m, and m
		// stops the resolution before a is visited again. a 2.0.0 is no longer in the
		// range of a: no self-requirement
		LibraryTestFixtures.createLibrary("cyc49a", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc49a", V2, "cyc49a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc49b", V1, "cyc49a " + V1); //$NON-NLS-1$ //$NON-NLS-2$

		requireAndBuild("cyc49a", ANY, "cyc49b", V1, "cyc49m", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		// the only error is the missing library: a is neither reported as requiring
		// itself nor blocked
		final List<String> errors = errors();
		assertEquals(1, errors.size(), errors::toString);
		assertTrue(errors.get(0).startsWith("Library cyc49m Version: 1.0.0 not available"), errors::toString); //$NON-NLS-1$
		assertLinked("cyc49b", V1); //$NON-NLS-1$
		assertNotLinked("cyc49m"); //$NON-NLS-1$
		// a 2.0.0 is outside of the range of a when the resolution stops: a library
		// is never linked in a version that its range excludes. a is not resolved
		// again before the stop, so it is left as it was before the build, like a
		// library that is not visited before the stop: here it was not linked
		assertNotLinked("cyc49a"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testExistingLinkOfALibraryRequiringItselfIsRemovedIfAnotherLibraryCannotBeResolved() throws Exception {
		// a 1.0.0 requires itself in 2.0.0 and is linked from an earlier build. The
		// project requires a, the missing library m and z sorted by name: m stops
		// the resolution after a was resolved, while z is still to be visited. a is
		// reported as requiring itself and must not stay linked, although the links
		// of the libraries that were not resolved are kept
		final var uri = LibraryTestFixtures.createLibrary("cyc50a", V1, "cyc50a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc50z", V1); //$NON-NLS-1$
		assertTrue(LibraryManager.INSTANCE.importLibrary(project, uri, false, false));
		assertLinked("cyc50a", V1); //$NON-NLS-1$

		requireAndBuild("cyc50a", V1, "cyc50m", V1, "cyc50z", V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final List<String> errors = errors();
		assertEquals(2, errors.size(), errors::toString);
		assertTrue(errors.contains("Library cyc50a 1.0.0 requires itself (version 2.0.0)."), errors::toString); //$NON-NLS-1$
		assertTrue(errors.stream().anyMatch(error -> error.startsWith("Library cyc50m Version: 1.0.0 not available")), //$NON-NLS-1$
				errors::toString);
		assertNotLinked("cyc50a"); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testExistingLinksOfACycleAreRemovedIfALibraryCannotBeResolvedAfterTheCycleIsReported() throws Exception {
		// a and b require each other and are linked from an earlier build, a narrows
		// w to 2.0.0. The cycle is reported and blocked, which widens the range of w
		// again: w 3.0.0 requires the missing libraries m1 and m2, and the first of
		// them stops the resolution while the other one is still to be visited. The
		// reported libraries must not stay linked
		final var uriA = LibraryTestFixtures.createLibrary("cyc51a", V1, "cyc51b " + V1, "cyc51w " + V2); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final var uriB = LibraryTestFixtures.createLibrary("cyc51b", V1, "cyc51a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc51w", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc51w", "3.0.0", "cyc51m1 " + V1, "cyc51m2 " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		assertTrue(LibraryManager.INSTANCE.importLibrary(project, uriA, false, false));
		assertTrue(LibraryManager.INSTANCE.importLibrary(project, uriB, false, false));
		assertLinked("cyc51a", V1); //$NON-NLS-1$
		assertLinked("cyc51b", V1); //$NON-NLS-1$

		requireAndBuild("cyc51a", V1, "cyc51w", "[1.0.0-4.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		final List<String> errors = errors();
		assertEquals(2, errors.size(), errors::toString);
		assertTrue(errors.contains("Cyclic library dependency: cyc51a 1.0.0 -> cyc51b 1.0.0 -> cyc51a 1.0.0."), //$NON-NLS-1$
				errors::toString);
		// the order of m1 and m2 is not defined: either of them stops the resolution
		assertTrue(errors.stream().anyMatch(error -> error.startsWith("Library cyc51m1 Version: 1.0.0 not available") //$NON-NLS-1$
				|| error.startsWith("Library cyc51m2 Version: 1.0.0 not available")), errors::toString); //$NON-NLS-1$
		assertNotLinked("cyc51a", "cyc51b"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testExistingLinkOfCyclicLibraryIsRemoved() throws Exception {
		final var uri = LibraryTestFixtures.createLibrary("cyc13a", V1, "cyc13b " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc13b", V1, "cyc13a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(LibraryManager.INSTANCE.importLibrary(project, uri, false, false));
		assertLinked("cyc13a", V1); //$NON-NLS-1$

		requireAndBuild("cyc13a", V1); //$NON-NLS-1$

		assertEquals(List.of("Cyclic library dependency: cyc13a 1.0.0 -> cyc13b 1.0.0 -> cyc13a 1.0.0."), errors()); //$NON-NLS-1$
		assertNotLinked("cyc13a", "cyc13b"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(60)
	void testRangeThatChangesTheChoiceOfTheLinkedVersionTakesPartInTheInstability() throws Exception {
		// x is linked in 1.0.0, which is taken while the range allows it. x 1.0.0
		// requires b 2.0.0 and f 1.0.0,
		// x 2.0.0 requires b 1.0.0, b 2.0.0 requires x 2.0.0, b 1.0.0 nothing: b
		// selects x by excluding the linked
		// version, which the newest version in the range does not show. f only follows
		// x
		final var uri = LibraryTestFixtures.createLibrary("cyc43x", V1, "cyc43b " + V2, "cyc43f " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc43x", V2, "cyc43b " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc43b", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc43b", V2, "cyc43x " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc43f", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc43f", V2); //$NON-NLS-1$
		assertTrue(LibraryManager.INSTANCE.importLibrary(project, uri, false, false));
		assertLinked("cyc43x", V1); //$NON-NLS-1$

		requireAndBuild("cyc43b", ANY, "cyc43f", ANY, "cyc43x", ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		assertUnstableOnly(errors(), "cyc43b", "cyc43x"); //$NON-NLS-1$ //$NON-NLS-2$
		assertNotLinked("cyc43b", "cyc43x"); //$NON-NLS-1$ //$NON-NLS-2$
		assertLinked("cyc43f", V2); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testRangeOfALibraryOfAReferencedProjectThatKeepsItsVersionDoesNotTakePartInTheInstability() throws Exception {
		// r is provided by a referenced project in 1.0.0 and requires c 1.0.0 and n. a
		// 1.0.0 requires r, c 1.0.0
		// requires a 2.0.0, c 2.0.0 requires a 1.0.0: a, r and c select each other. n
		// narrows the range of r,
		// which does not change that the referenced project provides it
		LibraryTestFixtures.createLibrary("cyc42a", V1, "cyc42r " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc42a", V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc42c", V1, "cyc42a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc42c", V2, "cyc42a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc42n", V1, "cyc42r [1.0.0-2.0.0)"); //$NON-NLS-1$ //$NON-NLS-2$
		final IProject referenced = ProjectCreator
				.of("cyc42r", ResourcesPlugin.getWorkspace().getRoot().getLocation().append("cyc42r")) //$NON-NLS-1$ //$NON-NLS-2$
				.create(new NullProgressMonitor());
		try {
			final var manifest = ManifestHelper.getContainerManifest(referenced);
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc42c", V1)); //$NON-NLS-1$
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc42n", ANY)); //$NON-NLS-1$
			ManifestHelper.saveManifest(manifest);
			setReferencedProjects(referenced);

			requireAndBuild("cyc42a", ANY, "cyc42c", ANY); //$NON-NLS-1$ //$NON-NLS-2$

			final List<String> errors = errors();
			assertUnstableOnly(errors, "cyc42a", "cyc42c", "cyc42r"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			// the referenced project is named with the version that it provides
			assertTrue(errors.get(0).endsWith(", cyc42r 1.0.0" + UNSTABLE_END), errors.get(0)); //$NON-NLS-1$
			assertNotLinked("cyc42a", "cyc42c", "cyc42n", "cyc42r"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		} finally {
			setReferencedProjects();
			LibraryTestFixtures.deleteProject(referenced.getName());
		}
	}

	@Test
	@Timeout(60)
	void testPermanentCycleThroughAReferencedProjectIsBlockedWithTheVersionsThatSelectEachOther() throws Exception {
		// a and b select each other as in cyc7. All versions of a require x, x requires
		// r, which is provided by a referenced project in 1.0.0 and requires a: a, x
		// and r are a cycle that holds during the whole oscillation
		LibraryTestFixtures.createLibrary("cyc52a", V1, "cyc52b " + V1, "cyc52x " + ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc52a", V2, "cyc52b " + V2, "cyc52x " + ANY); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.createLibrary("cyc52b", V1, "cyc52a " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc52b", V2, "cyc52a " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc52x", V1, "cyc52r " + ANY); //$NON-NLS-1$ //$NON-NLS-2$
		final IProject referenced = ProjectCreator
				.of("cyc52r", ResourcesPlugin.getWorkspace().getRoot().getLocation().append("cyc52r")) //$NON-NLS-1$ //$NON-NLS-2$
				.create(new NullProgressMonitor());
		try {
			final var manifest = ManifestHelper.getContainerManifest(referenced);
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc52a", ANY)); //$NON-NLS-1$
			ManifestHelper.saveManifest(manifest);
			setReferencedProjects(referenced);

			requireAndBuild("cyc52a", ANY, "cyc52b", ANY); //$NON-NLS-1$ //$NON-NLS-2$

			final List<String> errors = errors();
			assertUnstableOnly(errors, "cyc52a", "cyc52b", "cyc52r", "cyc52x"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
			assertTrue(errors.get(0).contains("cyc52r 1.0.0"), errors.get(0)); //$NON-NLS-1$
			assertNotLinked("cyc52a", "cyc52b", "cyc52r", "cyc52x"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		} finally {
			setReferencedProjects();
			LibraryTestFixtures.deleteProject(referenced.getName());
		}
	}

	@Test
	@Timeout(60)
	void testCompatibleCycleThroughAReferencedProjectNamesTheVersionItProvides() throws Exception {
		// r is provided by a referenced project in 1.0.0 and requires a 1.0.0, which
		// requires r 1.0.0
		LibraryTestFixtures.createLibrary("cyc48a", V1, "cyc48r " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		final IProject referenced = ProjectCreator
				.of("cyc48r", ResourcesPlugin.getWorkspace().getRoot().getLocation().append("cyc48r")) //$NON-NLS-1$ //$NON-NLS-2$
				.create(new NullProgressMonitor());
		try {
			final var manifest = ManifestHelper.getContainerManifest(referenced);
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc48a", V1)); //$NON-NLS-1$
			ManifestHelper.saveManifest(manifest);
			setReferencedProjects(referenced);

			requireAndBuild("cyc48a", V1); //$NON-NLS-1$

			assertEquals(List.of("Cyclic library dependency: cyc48a 1.0.0 -> cyc48r 1.0.0 -> cyc48a 1.0.0."), errors()); //$NON-NLS-1$
			assertNotLinked("cyc48a", "cyc48r"); //$NON-NLS-1$ //$NON-NLS-2$
		} finally {
			setReferencedProjects();
			LibraryTestFixtures.deleteProject(referenced.getName());
		}
	}

	@Test
	@Timeout(120)
	void testCausesOfAConflictCountInTheEstimatedMemoryOfTheResolution() throws Exception {
		// 20 libraries l require z in all versions, y requires z 2.0.0, the project z
		// 1.0.0: the range of z is empty
		// and the visit of z keeps the conflict with its 22 causes. The estimate is 20
		// * (512 + 64) for the visits of
		// l (one dependency each), 512 + 2 * 64 for y (one dependency, z affected), 512
		// for z and 22 * 64 for the
		// causes of the conflict: 14080 bytes, 12672 without the causes
		final List<String> requirements = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			final String name = String.format("cyc45l%02d", Integer.valueOf(i)); //$NON-NLS-1$
			LibraryTestFixtures.createLibrary(name, V1, "cyc45z " + ANY); //$NON-NLS-1$
			requirements.addAll(List.of(name, V1));
		}
		LibraryTestFixtures.createLibrary("cyc45y", V1, "cyc45z " + V2); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc45z", V1); //$NON-NLS-1$
		requirements.addAll(List.of("cyc45y", V1, "cyc45z", V1)); //$NON-NLS-1$ //$NON-NLS-2$
		final var manifest = ManifestHelper.getContainerManifest(project);
		for (int i = 0; i < requirements.size(); i += 2) {
			ManifestHelper.addDependency(manifest,
					ManifestHelper.createRequired(requirements.get(i), requirements.get(i + 1)));
		}
		ManifestHelper.saveManifest(manifest);

		buildWithHistoryLimit("13000"); //$NON-NLS-1$
		assertEquals(List.of(STOPPED_MESSAGE + STOPPED_END), errors());
		assertNotLinked("cyc45l00", "cyc45y", "cyc45z"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

		buildWithHistoryLimit("14080"); //$NON-NLS-1$
		assertEquals(List.of(), withoutConflicts(errors()));
		final List<String> causes = new ArrayList<>(List.of("Project: 1.0.0", "cyc45y: 2.0.0")); //$NON-NLS-1$ //$NON-NLS-2$
		for (int i = 0; i < 20; i++) {
			causes.add(String.format("cyc45l%02d: [1.0.0-3.0.0)", Integer.valueOf(i))); //$NON-NLS-1$
		}
		assertConflict("cyc45z", causes.toArray(String[]::new)); //$NON-NLS-1$
		assertLinked("cyc45l00", V1); //$NON-NLS-1$
		assertLinked("cyc45y", V1); //$NON-NLS-1$
		assertNotLinked("cyc45z"); //$NON-NLS-1$
	}

	@Test
	@Timeout(120)
	void testCancelledResolutionChangesNoLinkAndReportsNothing() throws Exception {
		LibraryTestFixtures.createLibrary("cyc46k", V1); //$NON-NLS-1$
		createOscillation("cyc46"); //$NON-NLS-1$
		requireAndBuild("cyc46k", V1); //$NON-NLS-1$
		assertLinked("cyc46k", V1); //$NON-NLS-1$

		// k is no longer required and the versions of a and b select each other; the
		// build is cancelled when the
		// resolution comes to b
		final var manifest = ManifestHelper.getContainerManifest(project);
		manifest.getDependencies().getRequired().clear();
		for (final String name : List.of("cyc46a", "cyc46b", "cyc46x")) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(name, ANY));
		}
		ManifestHelper.saveManifest(manifest);
		final NullProgressMonitor monitor = new NullProgressMonitor() {
			@Override
			public void setTaskName(final String name) {
				if (name.endsWith("cyc46b")) { //$NON-NLS-1$
					setCanceled(true);
				}
			}
		};
		try {
			project.build(IncrementalProjectBuilder.FULL_BUILD, monitor);
		} catch (final OperationCanceledException e) {
			// the build reports the cancellation
		}
		LibraryTestFixtures.waitForBuild();

		assertTrue(monitor.isCanceled(), "the resolution did not come to cyc46b"); //$NON-NLS-1$
		assertEquals(List.of(), errors());
		assertLinked("cyc46k", V1); //$NON-NLS-1$
		assertNotLinked("cyc46a", "cyc46b", "cyc46x"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(120)
	void testResolutionStoppedToLimitItsMemoryChangesNoLinkAndReportsNoCycle() throws Exception {
		LibraryTestFixtures.createLibrary("cyc44k", V1); //$NON-NLS-1$
		createOscillation("cyc44"); //$NON-NLS-1$
		requireAndBuild("cyc44k", V1); //$NON-NLS-1$
		assertLinked("cyc44k", V1); //$NON-NLS-1$

		// k is no longer required and the versions of a and b select each other, but
		// the resolution is stopped
		// after its first visit
		final var manifest = ManifestHelper.getContainerManifest(project);
		manifest.getDependencies().getRequired().clear();
		for (final String name : List.of("cyc44a", "cyc44b", "cyc44x")) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(name, ANY));
		}
		ManifestHelper.saveManifest(manifest);
		buildWithHistoryLimit("1"); //$NON-NLS-1$

		assertEquals(List.of(STOPPED_MESSAGE + STOPPED_END), errors());
		assertLinked("cyc44k", V1); //$NON-NLS-1$
		assertNotLinked("cyc44a", "cyc44b", "cyc44x"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Test
	@Timeout(120)
	void testResolutionStoppedToLimitItsMemoryReportsTheStopAndABrokenLink() throws Exception {
		LibraryTestFixtures.createLibrary("cyc60k", V1); //$NON-NLS-1$
		createOscillation("cyc60"); //$NON-NLS-1$
		requireAndBuild("cyc60k", V1); //$NON-NLS-1$
		// the link of k points to a folder that does not exist
		final var link = project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder("cyc60k"); //$NON-NLS-1$
		link.createLink(link.getLocation().append("missing"), //$NON-NLS-1$
				IResource.REPLACE | IResource.ALLOW_MISSING_LOCAL, null);

		final var manifest = ManifestHelper.getContainerManifest(project);
		manifest.getDependencies().getRequired().clear();
		for (final String name : List.of("cyc60a", "cyc60b", "cyc60x")) { //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(name, ANY));
		}
		ManifestHelper.saveManifest(manifest);
		// the broken link still aborts the build
		assertThrows(OperationCanceledException.class, () -> buildWithHistoryLimit("1")); //$NON-NLS-1$
		LibraryTestFixtures.waitForBuild();

		assertEquals(List.of(STOPPED_MESSAGE + STOPPED_END), errors());
		final IMarker[] linkMarkers = link.findMarkers(FordiacErrorMarker.LIBRARY_MARKER, true, IResource.DEPTH_ZERO);
		assertEquals(1, linkMarkers.length);
		final String location = linkMarkers[0].getAttribute(IMarker.LOCATION, ""); //$NON-NLS-1$
		assertTrue(location.startsWith("Library: cyc60k "), location); //$NON-NLS-1$
	}

	@Test
	@Timeout(120)
	void testManifestReplacedBeforeARepeatedStateIsReadAgain() throws Exception {
		createOscillation("cyc61"); //$NON-NLS-1$
		// while b is resolved the second time, its installed version is replaced by
		// one that requires nothing, as an update in another project can do. This
		// happens at the next check for cancellation: after the old manifest was read
		// and before the resolution finds that it repeats
		final NullProgressMonitor monitor = new NullProgressMonitor() {
			private int resolutionsOfB;
			private boolean replaced;

			@Override
			public void setTaskName(final String name) {
				if (name.endsWith("cyc61b")) { //$NON-NLS-1$
					resolutionsOfB++;
				}
			}

			@Override
			public boolean isCanceled() {
				if (resolutionsOfB == 2 && !replaced) {
					replaced = true;
					try {
						LibraryTestFixtures.createLibrary("cyc61b", V1); //$NON-NLS-1$
					} catch (final IOException e) {
						throw new UncheckedIOException(e);
					}
				}
				return super.isCanceled();
			}
		};
		final var manifest = ManifestHelper.getContainerManifest(project);
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc61a", ANY)); //$NON-NLS-1$
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc61x", ANY)); //$NON-NLS-1$
		ManifestHelper.saveManifest(manifest);
		project.build(IncrementalProjectBuilder.FULL_BUILD, monitor);
		LibraryTestFixtures.waitForBuild();

		assertEquals(List.of(), errors());
		assertLinked("cyc61a", V2); //$NON-NLS-1$
		assertLinked("cyc61b", V1); //$NON-NLS-1$
		assertLinked("cyc61x", V1); //$NON-NLS-1$
	}

	@Test
	@Timeout(120)
	void testResolutionEndsIfTheDownloadsOfTwoVersionsShareOneFolder() throws Exception {
		// a 1.0.0 requires test02 1.1.0, a 2.0.0 requires test02 1.0.0, which
		// requires a 1.0.0. Both archives of test02 use the same folder, so every
		// download replaces the other version
		LibraryTestFixtures.createLibrary("cyc62a", V1, "test02 1.1.0"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary("cyc62a", V2, "test02 " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		final Path temp = Files.createTempDirectory("library"); //$NON-NLS-1$
		final Path first = temp.resolve("first.zip"); //$NON-NLS-1$
		final Path second = temp.resolve("second.zip"); //$NON-NLS-1$
		LibraryTestFixtures.writeArchive(first, "test02-1.0.0", "test02", V1, "cyc62a " + V1); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		LibraryTestFixtures.writeArchive(second, "test02-1.0.0", "test02", "1.1.0"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		assertEquals(List.of(), LibraryTestFixtures.getExtractedVersions("test02")); //$NON-NLS-1$
		// cancels a resolution that does not end
		final NullProgressMonitor monitor = new NullProgressMonitor() {
			private int resolutions;

			@Override
			public void setTaskName(final String name) {
				if (name.endsWith("test02") && ++resolutions > 50) { //$NON-NLS-1$
					setCanceled(true);
				}
			}
		};
		final var manifest = ManifestHelper.getContainerManifest(project);
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("cyc62a", ANY)); //$NON-NLS-1$
		ManifestHelper.addDependency(manifest, ManifestHelper.createRequired("test02", ANY)); //$NON-NLS-1$
		ManifestHelper.saveManifest(manifest);
		final boolean previous = LibraryTestFixtures.setMockDownloaderActive(true);
		try {
			MockDownloader.REPLACED_ARCHIVES.put("test02-1.0.0", first); //$NON-NLS-1$
			MockDownloader.REPLACED_ARCHIVES.put("test02-1.1.0", second); //$NON-NLS-1$
			project.build(IncrementalProjectBuilder.FULL_BUILD, monitor);
		} catch (final OperationCanceledException e) {
			// checked below
		} finally {
			MockDownloader.REPLACED_ARCHIVES.clear();
			LibraryTestFixtures.setMockDownloaderActive(previous);
			Files.delete(first);
			Files.delete(second);
			Files.delete(temp);
		}
		LibraryTestFixtures.waitForBuild();

		assertFalse(monitor.isCanceled(), "the resolution did not end"); //$NON-NLS-1$
		assertUnstableOnly(errors(), "cyc62a", "test02"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	@Timeout(120)
	void testRangeOfASharedLibraryCanNarrowMoreThanAHundredTimes() throws Exception {
		// every library of the chain narrows the range of the shared library once more:
		// no limit of visits
		final int length = 105;
		for (int i = 0; i < length; i++) {
			final String shared = "cyc14s [1.0.0-" + (150 - i) + ".0.0)"; //$NON-NLS-1$ //$NON-NLS-2$
			LibraryTestFixtures.createLibrary("cyc14l" + i, V1, i + 1 < length //$NON-NLS-1$
					? new String[] { "cyc14l" + (i + 1) + " " + V1, shared } //$NON-NLS-1$ //$NON-NLS-2$
					: new String[] { shared });
		}
		LibraryTestFixtures.createLibrary("cyc14s", V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary("cyc14s", V2); //$NON-NLS-1$

		requireAndBuild("cyc14l0", V1); //$NON-NLS-1$

		assertEquals(List.of(), errors());
		assertLinked("cyc14l0", V1); //$NON-NLS-1$
		assertLinked("cyc14l" + (length - 1), V1); //$NON-NLS-1$
		assertLinked("cyc14s", V2); //$NON-NLS-1$
	}

	/**
	 * Libraries {@code <prefix>a}, {@code <prefix>b} and {@code <prefix>x}: a 2.0.0
	 * requires b and narrows x to 1.0.0, b requires a 1.0.0, so that the versions
	 * of a and b select each other. x has no requirements.
	 */
	private static void createOscillation(final String prefix) throws Exception {
		createOscillation(prefix + "a", prefix + "b", prefix + "x"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/**
	 * The same with the names given: the manifest of the project keeps its
	 * requirements sorted by name, so the names decide in which order the libraries
	 * are required.
	 */
	private static void createOscillation(final String a, final String b, final String x) throws Exception {
		LibraryTestFixtures.createLibrary(a, V1);
		LibraryTestFixtures.createLibrary(a, V2, b + " " + V1, x + " " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(b, V1, a + " " + V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(x, V1);
		LibraryTestFixtures.createLibrary(x, V2);
	}

	/**
	 * Libraries {@code <prefix>a}, {@code <prefix>b} and {@code <prefix>x}: a 2.0.0
	 * requires b 1.0.0 and narrows x to 1.0.0, b 1.0.0 requires a 1.0.0, a 1.0.0
	 * requires b 2.0.0, which requires nothing. At no time do a and b require each
	 * other, but the requirements of their versions go around.
	 */
	private static void createCrossOscillation(final String a, final String b, final String x) throws Exception {
		LibraryTestFixtures.createLibrary(a, V1, b + " " + V2); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(a, V2, b + " " + V1, x + " " + V1); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.createLibrary(b, V1, a + " " + V1); //$NON-NLS-1$
		LibraryTestFixtures.createLibrary(b, V2);
		LibraryTestFixtures.createLibrary(x, V1);
		LibraryTestFixtures.createLibrary(x, V2);
	}

	/**
	 * a and b are reported and not linked, x does not belong to the instability and
	 * is linked in its newest version.
	 */
	private void assertOscillationOnly(final String prefix) throws Exception {
		assertOscillationOnly(prefix + "a", prefix + "b", prefix + "x"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	private void assertOscillationOnly(final String a, final String b, final String x) throws Exception {
		assertUnstableOnly(errors(), Stream.of(a, b).sorted().toArray(String[]::new));
		assertNotLinked(a, b);
		assertLinked(x, V2);
	}

	/**
	 * The libraries that a message about unstable versions names, in their order.
	 * Every library is named with the versions it was resolved in, ascending and
	 * separated by "/".
	 */
	private static List<String> unstableLibraries(final String message) {
		assertTrue(message.startsWith(UNSTABLE_MESSAGE) && message.endsWith(UNSTABLE_END), message);
		return Arrays
				.stream(message.substring(UNSTABLE_MESSAGE.length(), message.length() - UNSTABLE_END.length())
						.split(", ")) //$NON-NLS-1$
				.map(entry -> {
					final Matcher matcher = UNSTABLE_ENTRY.matcher(entry);
					assertTrue(matcher.matches(), message);
					// each version once, ascending
					final List<Version> versions = Arrays.stream(matcher.group(2).split("/")) //$NON-NLS-1$
							.map(Version::parseVersion).toList();
					assertEquals(versions.stream().distinct().sorted().toList(), versions, message);
					return matcher.group(1);
				}).toList();
	}

	/**
	 * The only error is the message about the unstable versions of the libraries,
	 * which are given sorted by name.
	 */
	private static void assertUnstableOnly(final List<String> errors, final String... libraries) {
		assertEquals(1, errors.size(), errors::toString);
		assertEquals(List.of(libraries), unstableLibraries(errors.get(0)));
	}

	/**
	 * One of the errors is the message about the unstable versions of the
	 * libraries, which are given sorted by name.
	 */
	private static void assertUnstableReported(final List<String> errors, final String... libraries) {
		assertTrue(errors.stream().anyMatch(message -> message.startsWith(UNSTABLE_MESSAGE)
				&& List.of(libraries).equals(unstableLibraries(message))), errors::toString);
	}

	private static List<String> withoutConflicts(final List<String> errors) {
		return errors.stream().filter(message -> !message.contains("version range is empty")).toList(); //$NON-NLS-1$
	}

	private List<String> conflictsOf(final String symbolicName) throws Exception {
		return errors().stream()
				.filter(message -> message.startsWith("Library " + symbolicName + ": version range is empty")) //$NON-NLS-1$ //$NON-NLS-2$
				.toList();
	}

	/**
	 * The library has one conflict marker, and its causes are the given
	 * requirements, each as "name: range".
	 */
	private void assertConflict(final String symbolicName, final String... causes) throws Exception {
		final List<String> conflicts = conflictsOf(symbolicName);
		assertEquals(1, conflicts.size(), conflicts.toString());
		final String prefix = "Library " + symbolicName + ": version range is empty - caused by: "; //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(conflicts.get(0).startsWith(prefix), conflicts.get(0));
		assertEquals(Set.of(causes), Set.of(conflicts.get(0).substring(prefix.length()).split(", "))); //$NON-NLS-1$
	}

	private List<String> errors() throws Exception {
		return Arrays
				.stream(project.getFile(LibraryManager.MANIFEST).findMarkers(FordiacErrorMarker.LIBRARY_MARKER, true,
						IResource.DEPTH_ZERO))
				.filter(marker -> marker.getAttribute(IMarker.SEVERITY,
						IMarker.SEVERITY_INFO) == IMarker.SEVERITY_ERROR)
				.map(marker -> marker.getAttribute(IMarker.MESSAGE, "")).toList(); //$NON-NLS-1$
	}

	private void assertLinked(final String symbolicName, final String version) {
		LibraryAssert.assertLibraryLinked(project, symbolicName, version, TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME);
	}

	private void assertNotLinked(final String... symbolicNames) {
		for (final String symbolicName : symbolicNames) {
			assertFalse(project.getFolder(TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME).getFolder(symbolicName).exists(),
					symbolicName + " is linked"); //$NON-NLS-1$
		}
	}

	/**
	 * The libraries that the messages about cycles and unstable versions name are
	 * not linked.
	 */
	private void assertReportedLibrariesNotLinked() throws Exception {
		for (final String message : errors()) {
			final Matcher cycle = CYCLE_MESSAGE.matcher(message);
			if (cycle.matches()) {
				Arrays.stream(cycle.group(1).split(" -> ")).map(step -> step.substring(0, step.indexOf(' '))) //$NON-NLS-1$
						.forEach(this::assertNotLinked);
				if (cycle.group(2) != null) {
					assertNotLinked(cycle.group(2).split(", ")); //$NON-NLS-1$
				}
			} else if (message.startsWith(UNSTABLE_MESSAGE) && message.endsWith(UNSTABLE_END)) {
				// each library is named with the versions it was resolved in
				assertNotLinked(Arrays
						.stream(message.substring(UNSTABLE_MESSAGE.length(), message.length() - UNSTABLE_END.length())
								.split(", ")) //$NON-NLS-1$
						.map(entry -> entry.split(" ")[0]).toArray(String[]::new)); //$NON-NLS-1$
			} else {
				final Matcher self = SELF_MESSAGE.matcher(message);
				if (self.matches()) {
					assertNotLinked(self.group(1));
				}
			}
		}
	}

	/**
	 * Builds with the threshold of the estimated memory of the resolution in bytes.
	 */
	private void buildWithHistoryLimit(final String bytes) throws Exception {
		System.setProperty(HISTORY_LIMIT_PROPERTY, bytes);
		try {
			build();
		} finally {
			System.clearProperty(HISTORY_LIMIT_PROPERTY);
		}
	}

	private void setReferencedProjects(final IProject... referenced) throws Exception {
		final var description = project.getDescription();
		description.setReferencedProjects(referenced);
		project.setDescription(description, null);
	}

	/**
	 * Adds the libraries as dependencies of the project, each as symbolic name and
	 * version, and builds.
	 */
	private void requireAndBuild(final String... requirements) throws Exception {
		final var manifest = ManifestHelper.getContainerManifest(project);
		for (int i = 0; i < requirements.length; i += 2) {
			ManifestHelper.addDependency(manifest, ManifestHelper.createRequired(requirements[i], requirements[i + 1]));
		}
		ManifestHelper.saveManifest(manifest);
		build();
		// the graphs of the tests are small: the guard against too much memory must not
		// be what ends the resolution
		final List<String> errors = errors();
		assertFalse(errors.stream().anyMatch(error -> error.startsWith(STOPPED_MESSAGE)), errors.toString());
	}

	private void build() throws Exception {
		// a build that does not end is cancelled, so that the test fails instead of
		// hanging in the build
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor();
		try {
			watchdog.schedule(() -> monitor.setCanceled(true), BUILD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
			project.build(IncrementalProjectBuilder.FULL_BUILD, monitor);
		} finally {
			watchdog.shutdownNow();
		}
		assertFalse(monitor.isCanceled(), "the build did not end within " + BUILD_TIMEOUT_SECONDS + " s"); //$NON-NLS-1$ //$NON-NLS-2$
		LibraryTestFixtures.waitForBuild();
	}
}
