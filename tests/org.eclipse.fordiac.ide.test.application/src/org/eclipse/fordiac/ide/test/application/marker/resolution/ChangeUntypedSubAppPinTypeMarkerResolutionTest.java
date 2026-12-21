/*******************************************************************************
 * Copyright (c) 2026 Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Jobst - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.application.marker.resolution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Path;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.application.marker.resolution.ChangeUntypedSubAppPinTypeMarkerResolution;
import org.eclipse.fordiac.ide.application.marker.resolution.FordiacMarkerResolutionGenerator;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.errormarker.FordiacErrorMarker;
import org.eclipse.fordiac.ide.model.libraryElement.AutomationSystem;
import org.eclipse.fordiac.ide.model.libraryElement.Connection;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.UntypedSubApp;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.util.LibraryElementValidator;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.systemmanagement.SystemManager;
import org.eclipse.fordiac.ide.test.model.FordiacProjectLoader;
import org.eclipse.jface.dialogs.MessageDialog;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;

@SuppressWarnings({ "nls", "static-method" })
class ChangeUntypedSubAppPinTypeMarkerResolutionTest {

	private static final String PROJECT_PATH = "data/ChangeUntypedSubAppPinTypeMarkerResolutionTest";
	private static final String SYSTEM_NAME = "ChangeUntypedSubAppPinTypeMarkerResolutionTest";
	private static final String SYSTEM_FILE_NAME = SYSTEM_NAME + ".sys";

	private static IProject project;
	private static AutomationSystem system;

	@BeforeAll
	static void loadProject() throws Exception {
		SystemManager.INSTANCE.name();
		final Bundle bundle = FrameworkUtil.getBundle(ChangeUntypedSubAppPinTypeMarkerResolutionTest.class);
		final FordiacProjectLoader loader = new FordiacProjectLoader(bundle, new Path(PROJECT_PATH));
		project = loader.getEclipseProject();
		project.build(IncrementalProjectBuilder.FULL_BUILD, null);
		system = loader.getAutomationSystem(SYSTEM_NAME);
	}

	@AfterAll
	static void disposeProject() throws Exception {
		if (project != null && project.exists()) {
			TypeLibraryManager.INSTANCE.removeProject(project);
			project.delete(false, true, new NullProgressMonitor());
		}
	}

	/*-
	 * source.intOut (INT) -> child.pin (DINT->INT) -> root.pin (DINT->INT) -> destination.intIn (INT).
	 * Fix validates the path; undo restores DINT.
	 */
	@Test
	void leftMarkerResolutionUpdatesNestedOutputAndSupportsUndo() throws Exception {
		final Connection mismatch = connection("LeftSimple", false, "pin", "intIn");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final TestResolution resolution = resolveMarker(mismatch);
		final AutomationSystem applied = resolution.system();
		final Connection fixed = connection(applied, "LeftSimple", false, "pin", "intIn");
		final var root = rootSubapp(applied, "LeftSimple");
		final Connection internal = connection(applied, "LeftSimple", true, "pin", "pin");
		final Connection leaf = nestedSubapp(root, "child").getSubAppNetwork().getDataConnections().getFirst();
		assertEquals(ElementaryTypes.INT, fixed.getSource().getType());
		assertEquals(ElementaryTypes.INT, internal.getSource().getType());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
		assertTrue(internal.validateTypeMismatch(null, Map.of()));
		assertTrue(leaf.validateTypeMismatch(null, Map.of()));

		resolution.undoCommands();
		assertEquals(ElementaryTypes.DINT, root.getInterface().getVariable("pin").getType());
	}

	/*-
	 * source.goodOut (DINT) -> root.pin (BOOL->DINT) -> child.pin (BOOL->DINT) -> destination.goodIn (DINT).
	 * Fix validates the path; undo restores BOOL.
	 */
	@Test
	void rightMarkerResolutionUpdatesNestedInput() throws Exception {
		final Connection mismatch = connection("RightSimple", false, "goodOut", "pin");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final TestResolution resolution = resolveMarker(mismatch);
		final AutomationSystem applied = resolution.system();
		final Connection fixed = connection(applied, "RightSimple", false, "goodOut", "pin");
		final var root = rootSubapp(applied, "RightSimple");
		final Connection internal = connection(applied, "RightSimple", true, "pin", "pin");
		final Connection leaf = nestedSubapp(root, "child").getSubAppNetwork().getDataConnections().getFirst();
		assertEquals(ElementaryTypes.DINT, fixed.getDestination().getType());
		assertEquals(ElementaryTypes.DINT, internal.getDestination().getType());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
		assertTrue(internal.validateTypeMismatch(null, Map.of()));
		assertTrue(leaf.validateTypeMismatch(null, Map.of()));

		resolution.undoCommands();
		assertEquals(ElementaryTypes.BOOL, root.getInterface().getVariable("pin").getType());
	}

	/*-
	 * source.dintInOut (DINT) -> root.pin (BOOL->DINT) -> child.pin (BOOL->DINT) -> destination.intIn (INT).
	 * Fix repairs the marked connection but leaves the leaf mismatch.
	 */
	@Test
	void rightTraversalUsesInOutCompatibilityAsBestEffortHeuristic() throws Exception {
		final Connection mismatch = connection("RightInOutHeuristic", false, "dintInOut", "pin");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarker(mismatch).system();
		final Connection fixed = connection(applied, "RightInOutHeuristic", false, "dintInOut", "pin");
		final var root = rootSubapp(applied, "RightInOutHeuristic");
		final Connection internal = connection(applied, "RightInOutHeuristic", true, "pin", "pin");
		final Connection leaf = nestedSubapp(root, "child").getSubAppNetwork().getDataConnections().getFirst();

		assertEquals(ElementaryTypes.DINT, root.getInterface().getVariable("pin").getType());
		assertEquals(ElementaryTypes.DINT, nestedSubapp(root, "child").getInterface().getVariable("pin").getType());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
		assertTrue(internal.validateTypeMismatch(null, Map.of()));
		assertFalse(leaf.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * root.output (BOOL[0..3]->INT[0..3]) -> destination.intArrayIn (INT[0..3]).
	 */
	@Test
	void markerResolutionChangesArrayElementTypeWithExistingBounds() throws Exception {
		final Connection mismatch = connection("ArrayMismatch", false, "output", "intArrayIn");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarker(mismatch).system();
		final Connection fixed = connection(applied, "ArrayMismatch", false, "output", "intArrayIn");
		final var output = assertInstanceOf(VarDeclaration.class, fixed.getSource());
		assertEquals(ElementaryTypes.INT, output.getType());
		assertEquals("0..3", output.getArraySizeString());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * endpoint.badOut (BOOL) and lintOut (LINT) -> failed.pin (DINT); endpoint.goodOut (DINT) -> successful.pin (DINT).
	 * Both feed root.pin (DINT) -> destination.intIn (INT); the marked connection stays mismatched.
	 */
	@Test
	void markerResolutionDoesNotPartiallyEditConflictingLeftBranches() throws Exception {
		final Connection mismatch = connection("LeftSibling", false, "pin", "intIn");
		final AutomationSystem applied = resolveMarker(mismatch).system();
		final var root = rootSubapp(applied, "LeftSibling");
		final Connection fixed = connection(applied, "LeftSibling", false, "pin", "intIn");
		final Connection successful = connection(applied, "LeftSibling",
				nestedSubapp(root, "successful").getInterface().getVariable("pin"),
				root.getInterface().getVariable("pin"));
		final Connection failed = connection(applied, "LeftSibling",
				nestedSubapp(root, "failed").getInterface().getVariable("pin"), root.getInterface().getVariable("pin"));
		assertEquals(ElementaryTypes.DINT, root.getInterface().getVariable("pin").getType());
		assertEquals(ElementaryTypes.DINT, successful.getSource().getType());
		assertEquals(ElementaryTypes.DINT, failed.getSource().getType());
		assertFalse(fixed.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * Initially, goodOut (DINT) -> root.pin (BOOL->DINT) -> successful.pin (BOOL->DINT) -> endpoint.goodIn (DINT).
	 * root.pin (BOOL->DINT) -> failed.pin (BOOL) -> endpoint.badIn (BOOL)/intIn (INT).
	 * Fixes the successful branch; the failed branch's intIn connection stays mismatched.
	 */
	@Test
	void markerResolutionRetainsSuccessfulRightSibling() throws Exception {
		final Connection mismatch = connection("RightSibling", false, "goodOut", "pin");
		final AutomationSystem applied = resolveMarker(mismatch).system();
		final var root = rootSubapp(applied, "RightSibling");
		final Connection fixed = connection(applied, "RightSibling", false, "goodOut", "pin");
		final Connection successful = connection(applied, "RightSibling", root.getInterface().getVariable("pin"),
				nestedSubapp(root, "successful").getInterface().getVariable("pin"));
		final Connection failed = connection(applied, "RightSibling", root.getInterface().getVariable("pin"),
				nestedSubapp(root, "failed").getInterface().getVariable("pin"));
		assertEquals(ElementaryTypes.DINT, root.getInterface().getVariable("pin").getType());
		assertEquals(ElementaryTypes.DINT, successful.getDestination().getType());
		assertEquals(ElementaryTypes.BOOL, failed.getDestination().getType());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
		assertTrue(successful.validateTypeMismatch(null, Map.of()));
		assertFalse(failed.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * source.anyIntOut (ANY_INT) -> root.genericOut (BOOL->INT) -> destination.intIn (INT).
	 * Fix selects INT and validates both hops.
	 */
	@Test
	void genericInternalSourceDoesNotBlockMarkerResolution() throws Exception {
		final Connection external = connection("GenericSourceMismatch", false, "genericOut", "intIn");
		final Connection internal = connection("GenericSourceMismatch", true, "anyIntOut", "genericOut");
		assertFalse(internal.validateTypeMismatch(null, Map.of()));
		assertFalse(external.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarker(external).system();
		final Connection fixedInternal = connection(applied, "GenericSourceMismatch", true, "anyIntOut", "genericOut");
		final Connection fixedExternal = connection(applied, "GenericSourceMismatch", false, "genericOut", "intIn");
		assertEquals(ElementaryTypes.INT, fixedExternal.getSource().getType());
		assertTrue(fixedInternal.validateTypeMismatch(null, Map.of()));
		assertTrue(fixedExternal.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * source.badOut (BOOL) -> root.output (BOOL) -> destination.intIn (INT).
	 * The incompatible source leaves the marked mismatch.
	 */
	@Test
	void incompatibleInternalSourceRemainsUnresolved() throws Exception {
		final Connection external = connection("IncompatibleSourceMismatch", false, "output", "intIn");
		final Connection internal = connection("IncompatibleSourceMismatch", true, "badOut", "output");
		assertTrue(internal.validateTypeMismatch(null, Map.of()));
		assertFalse(external.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarker(external).system();
		final Connection fixedInternal = connection(applied, "IncompatibleSourceMismatch", true, "badOut", "output");
		final Connection fixedExternal = connection(applied, "IncompatibleSourceMismatch", false, "output", "intIn");
		assertEquals(ElementaryTypes.BOOL, fixedExternal.getSource().getType());
		assertTrue(fixedInternal.validateTypeMismatch(null, Map.of()));
		assertFalse(fixedExternal.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * ArrayScalarToArray: root.output (BOOL) -> destination.intArrayIn (INT[0..3]).
	 * ArrayArrayToScalar: root.output (BOOL[0..3]) -> destination.intIn (INT).
	 * ArrayRankChange: root.output (BOOL[0..3,0..1]) -> destination.intArrayIn (INT[0..3]).
	 * Each case checks the repaired shape and verifies undo restores the original declaration.
	 */
	@ParameterizedTest
	@CsvSource(value = { "ArrayScalarToArray, null, 0..3, intArrayIn", "ArrayArrayToScalar, 0..3, null, intIn",
			"ArrayRankChange, '0..3,0..1', 0..3, intArrayIn" }, nullValues = "null")
	void markerResolutionAppliesArrayBounds(final String applicationName, final String originalArraySize,
			final String expectedArraySize, final String destinationName) throws Exception {
		final Connection mismatch = connection(applicationName, false, "output", destinationName);
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final TestResolution resolution = resolveMarker(mismatch);
		final AutomationSystem applied = resolution.system();
		final VarDeclaration output = rootSubapp(applied, applicationName).getInterface().getVariable("output");
		assertEquals(ElementaryTypes.INT, output.getType());
		assertEquals(expectedArraySize, output.isArray() ? output.getArraySizeString() : null);
		assertTrue(connection(applied, applicationName, false, "output", destinationName).validateTypeMismatch(null,
				Map.of()));

		resolution.undoCommands();
		assertEquals(ElementaryTypes.BOOL, output.getType());
		assertEquals(originalArraySize, output.isArray() ? output.getArraySizeString() : null);
	}

	/*-
	 * root.pin (BOOL) -> first.intIn (INT) and root.pin (BOOL) -> second.intIn (INT).
	 * Both connections constrain root.pin to INT; applying both markers repairs them together.
	 */
	@Test
	void bulkMarkerResolutionAppliesCompatibleSharedPinConstraints() throws Exception {
		final Connection first = connection(system, "BulkCompatibleMarkers", 0);
		final Connection second = connection(system, "BulkCompatibleMarkers", 1);
		assertFalse(first.validateTypeMismatch(null, Map.of()));
		assertFalse(second.validateTypeMismatch(null, Map.of()));

		final TestResolution resolution = resolveMarkers(markerFor(first), markerFor(second));
		final AutomationSystem applied = resolution.system();
		final var pin = rootSubapp(applied, "BulkCompatibleMarkers").getInterface().getVariable("pin");
		assertEquals(ElementaryTypes.INT, pin.getType());
		assertTrue(connection(applied, "BulkCompatibleMarkers", 0).validateTypeMismatch(null, Map.of()));
		assertTrue(connection(applied, "BulkCompatibleMarkers", 1).validateTypeMismatch(null, Map.of()));

		resolution.undoCommands();
		assertEquals(ElementaryTypes.BOOL, pin.getType());
	}

	/*-
	 * source.anyIntOut (ANY_INT) -> root.rejectedPin (BOOL) and source.goodOut (DINT) -> root.allowedPin (BOOL).
	 * The generic change is rejected while the concrete change is applied; undo restores both pins to BOOL.
	 */
	@Test
	void bulkMarkerResolutionSkipsRejectedChangeAndAppliesAllowedChange() throws Exception {
		final Connection rejected = connection(system, "MixedRejectedAllowedMarkers", 0);
		final Connection allowed = connection(system, "MixedRejectedAllowedMarkers", 1);
		assertFalse(rejected.validateTypeMismatch(null, Map.of()));
		assertFalse(allowed.validateTypeMismatch(null, Map.of()));

		final TestResolution resolution = resolveMarkers(markerFor(rejected), markerFor(allowed));
		final AutomationSystem applied = resolution.system();
		final var rejectedPin = rootSubapp(applied, "MixedRejectedAllowedMarkers").getInterface()
				.getVariable("rejectedPin");
		final var allowedPin = rootSubapp(applied, "MixedRejectedAllowedMarkers").getInterface()
				.getVariable("allowedPin");
		assertEquals(ElementaryTypes.BOOL, rejectedPin.getType());
		assertEquals(ElementaryTypes.DINT, allowedPin.getType());
		assertFalse(connection(applied, "MixedRejectedAllowedMarkers", 0).validateTypeMismatch(null, Map.of()));
		assertTrue(connection(applied, "MixedRejectedAllowedMarkers", 1).validateTypeMismatch(null, Map.of()));

		resolution.undoCommands();
		assertEquals(ElementaryTypes.BOOL, rejectedPin.getType());
		assertEquals(ElementaryTypes.BOOL, allowedPin.getType());
	}

	/*-
	 * root.pin (DINT) -> first.badIn (BOOL) and root.pin (DINT) -> second.intIn (INT).
	 * Bulk resolution changes root.pin to BOOL, fixing the first connection and leaving the INT connection mismatched.
	 */
	@Test
	void bulkMarkerResolutionRepairsCompatibleBranchWithConflictingSharedPinConstraints() throws Exception {
		final Connection first = connection(system, "BulkConflictingMarkers", 0);
		final Connection second = connection(system, "BulkConflictingMarkers", 1);
		assertFalse(first.validateTypeMismatch(null, Map.of()));
		assertFalse(second.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarkers(markerFor(first), markerFor(second)).system();
		final var pin = rootSubapp(applied, "BulkConflictingMarkers").getInterface().getVariable("pin");
		assertEquals(ElementaryTypes.BOOL, pin.getType());
		assertTrue(connection(applied, "BulkConflictingMarkers", 0).validateTypeMismatch(null, Map.of()));
		assertFalse(connection(applied, "BulkConflictingMarkers", 1).validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * source.anyIntOut (ANY_INT) -> root.pin (ANY_INT) is incompatible but has no concrete type to infer.
	 * The quick fix must not be offered as a no-op.
	 */
	@Test
	void genericToGenericConnectionDoesNotOfferMarkerResolution() throws Exception {
		final Connection mismatch = connection("GenericToGenericMismatch", false, "anyIntOut", "pin");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));
		assertFalse(new FordiacMarkerResolutionGenerator().hasResolutions(markerFor(mismatch)));
	}

	/*-
	 * definer.intInOut (INT) -> root.inout (DINT->INT).
	 * Fix changes root.inout and its opposite (DINT->INT), validating the connection.
	 */
	@Test
	void inOutMarkerResolutionRequiresMutualCompatibility() throws Exception {
		final Connection mismatch = connection("InOutMismatch", false, "intInOut", "inout");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarker(mismatch).system();
		final Connection fixed = connection(applied, "InOutMismatch", false, "intInOut", "inout");
		assertEquals(ElementaryTypes.INT, fixed.getDestination().getType());
		assertEquals(ElementaryTypes.INT,
				assertInstanceOf(VarDeclaration.class, fixed.getDestination()).getInOutVarOpposite().getType());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
	}

	/*-
	 * root.inout (DINT->INT) -> destination.intInOut (INT).
	 * Fix changes root.inout and its opposite (DINT->INT), validating the connection.
	 */
	@Test
	void inOutSourceMarkerResolutionRequiresMutualCompatibility() throws Exception {
		final Connection mismatch = connection("InOutSourceMismatch", false, "inout", "intInOut");
		assertFalse(mismatch.validateTypeMismatch(null, Map.of()));

		final AutomationSystem applied = resolveMarker(mismatch).system();
		final Connection fixed = connection(applied, "InOutSourceMismatch", false, "inout", "intInOut");
		assertEquals(ElementaryTypes.INT, fixed.getSource().getType());
		assertEquals(ElementaryTypes.INT,
				assertInstanceOf(VarDeclaration.class, fixed.getSource()).getInOutVarOpposite().getType());
		assertTrue(fixed.validateTypeMismatch(null, Map.of()));
	}

	private static TestResolution resolveMarker(final Connection connection) throws Exception {
		return resolveMarkers(markerFor(connection));
	}

	private static TestResolution resolveMarkers(final IMarker... markers) throws Exception {
		final var generator = new FordiacMarkerResolutionGenerator();
		for (final IMarker marker : markers) {
			assertTrue(generator.hasResolutions(marker));
			final var resolutions = generator.getResolutions(marker);
			assertEquals(1, resolutions.length);
			assertInstanceOf(ChangeUntypedSubAppPinTypeMarkerResolution.class, resolutions[0]);
		}

		// apply resolution in-memory
		final var applied = new TestResolution(markers[0]);
		final boolean automatedMode = MessageDialog.AUTOMATED_MODE;
		try {
			MessageDialog.AUTOMATED_MODE = true;
			applied.run(markers, new NullProgressMonitor());
		} finally {
			MessageDialog.AUTOMATED_MODE = automatedMode;
		}
		return applied;
	}

	private static IMarker markerFor(final Connection connection) throws Exception {
		final List<IMarker> markers = Arrays
				.stream(project.getFile(SYSTEM_FILE_NAME).findMarkers(FordiacErrorMarker.PROBLEM_MARKER, true,
						IResource.DEPTH_ZERO))
				.filter(marker -> FordiacErrorMarker
						.getCode(marker) == LibraryElementValidator.CONNECTION__VALIDATE_TYPE_MISMATCH)
				.filter(marker -> EcoreUtil.getURI(connection).equals(FordiacErrorMarker.getTargetUri(marker)))
				.toList();
		assertEquals(1, markers.size());
		return markers.getFirst();
	}

	private static Connection connection(final String applicationName, final boolean internal, final String sourceName,
			final String destinationName) {
		return connection(system, applicationName, internal, sourceName, destinationName);
	}

	private static Connection connection(final AutomationSystem system, final String applicationName,
			final boolean internal, final String sourceName, final String destinationName) {
		final var application = system.getApplicationNamed(applicationName);
		assertNotNull(application);
		final var network = internal ? rootSubapp(system, applicationName).getSubAppNetwork()
				: application.getFBNetwork();
		return network.getDataConnections().stream()
				.filter(candidate -> sourceName.equals(candidate.getSource().getName())
						&& destinationName.equals(candidate.getDestination().getName()))
				.findFirst().orElseThrow();
	}

	private static Connection connection(final AutomationSystem system, final String applicationName, final int index) {
		return system.getApplicationNamed(applicationName).getFBNetwork().getDataConnections().get(index);
	}

	private static Connection connection(final AutomationSystem system, final String applicationName,
			final IInterfaceElement source, final IInterfaceElement destination) {
		return rootSubapp(system, applicationName).getSubAppNetwork().getDataConnections().stream()
				.filter(candidate -> candidate.getSource() == source && candidate.getDestination() == destination)
				.findFirst().orElseThrow();
	}

	private static UntypedSubApp rootSubapp(final AutomationSystem system, final String applicationName) {
		final var application = system.getApplicationNamed(applicationName);
		assertNotNull(application);
		return assertInstanceOf(UntypedSubApp.class, application.getFBNetwork().getElementNamed("root"));
	}

	private static UntypedSubApp nestedSubapp(final UntypedSubApp parent, final String name) {
		return assertInstanceOf(UntypedSubApp.class, parent.getSubAppNetwork().getElementNamed(name));
	}

	private static final class TestResolution extends ChangeUntypedSubAppPinTypeMarkerResolution {
		private final LibraryElementInfo info;

		TestResolution(final IMarker marker) {
			super(marker);
			info = getOrCreateInfo(marker.getResource());
		}

		@Override
		protected void commit(final IProgressMonitor monitor) {
			info.commands().execute();
		}

		void undoCommands() {
			info.commands().undo();
		}

		AutomationSystem system() {
			return assertInstanceOf(AutomationSystem.class, info.libraryElement());
		}
	}
}
