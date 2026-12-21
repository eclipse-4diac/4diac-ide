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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.eclipse.fordiac.ide.application.marker.resolution.TypeConstraint;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.GenericTypes;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.junit.jupiter.api.Test;

@SuppressWarnings({ "nls", "static-method" })
class TypeConstraintTest {
	@Test
	void validationDoesNotChangeBounds() {
		final var constraint = new TypeConstraint(createVarDeclaration(ElementaryTypes.DINT, true));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		constraint.addDestination(createVarDeclaration(ElementaryTypes.LINT, true));
		assertTrue(constraint.isValidSource(createVarDeclaration(ElementaryTypes.DINT, false)));
		assertTrue(constraint.isValidDestination(createVarDeclaration(ElementaryTypes.DINT, true)));
		assertFalse(constraint.isValidSource(createVarDeclaration(ElementaryTypes.BOOL, false)));
		assertFalse(constraint.isValidDestination(createVarDeclaration(ElementaryTypes.BOOL, true)));
		assertFalse(constraint.isValidSource(null));
		assertFalse(constraint.isValidDestination(null));
		assertEquals(Set.of(ElementaryTypes.INT), constraint.getLower());
		assertEquals(Set.of(ElementaryTypes.LINT), constraint.getUpper());
	}

	@Test
	void validationRequiresACommonCandidate() {
		final var lower = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, true));
		lower.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertFalse(lower.isValidSource(createVarDeclaration(ElementaryTypes.BOOL, false)));
		final var upper = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, true));
		upper.addDestination(createVarDeclaration(ElementaryTypes.INT, true));
		assertFalse(upper.isValidDestination(createVarDeclaration(ElementaryTypes.BOOL, true)));
	}

	@Test
	void validationAcceptsExistingOrNewCommonCandidate() {
		final var lower = new TypeConstraint(createVarDeclaration(ElementaryTypes.DINT, true));
		lower.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertTrue(lower.isValidSource(createVarDeclaration(ElementaryTypes.DINT, false)));
		final var upper = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, true));
		upper.addDestination(createVarDeclaration(ElementaryTypes.DINT, true));
		assertTrue(upper.isValidDestination(createVarDeclaration(ElementaryTypes.INT, true)));
	}

	@Test
	void validPreferredWinsOverBothBounds() {
		for (final boolean input : new boolean[] { true, false }) {
			final var constraint = new TypeConstraint(createVarDeclaration(ElementaryTypes.DINT, input));
			constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
			constraint.addDestination(createVarDeclaration(ElementaryTypes.LINT, true));
			assertScalar(ElementaryTypes.DINT, constraint);
		}
	}

	@Test
	void invalidPreferredFallsBackInDirectionOrder() {
		for (final boolean input : new boolean[] { true, false }) {
			final var constraint = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, input));
			constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
			constraint.addDestination(createVarDeclaration(ElementaryTypes.DINT, true));
			assertScalar(input ? ElementaryTypes.DINT : ElementaryTypes.INT, constraint);
		}
	}

	@Test
	void fallsBackToOtherBoundWhenFirstIsEmpty() {
		for (final boolean input : new boolean[] { true, false }) {
			final var lowerOnly = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, input));
			lowerOnly.addSource(createVarDeclaration(ElementaryTypes.INT, false));
			assertScalar(ElementaryTypes.INT, lowerOnly);

			final var upperOnly = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, input));
			upperOnly.addDestination(createVarDeclaration(ElementaryTypes.DINT, true));
			assertScalar(ElementaryTypes.DINT, upperOnly);
		}
	}

	@Test
	void incompatibleBoundsHaveNoCandidate() {
		for (final boolean input : new boolean[] { true, false }) {
			final var constraint = new TypeConstraint(createVarDeclaration(ElementaryTypes.INT, input));
			constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
			constraint.addDestination(createVarDeclaration(ElementaryTypes.BOOL, true));
			assertNull(constraint.getCommonType());
		}
	}

	@Test
	void emptyBoundsReturnPreferred() {
		for (final boolean input : new boolean[] { true, false }) {
			final var preferred = new TypeConstraint(createVarDeclaration(ElementaryTypes.INT, input));
			assertScalar(ElementaryTypes.INT, preferred);
		}
	}

	@Test
	void scalarAndArrayBoundsConflict() {
		final var constraint = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, true));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "0..3"));
		constraint.addDestination(createVarDeclaration(ElementaryTypes.INT, true));
		assertNull(constraint.getCommonType());
	}

	@Test
	void selectedBoundRetainsItsSymbolicExpression() {
		final var constraint = new TypeConstraint(createVarDeclaration(ElementaryTypes.BOOL, true));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "0..SOURCE_LIMIT"));
		constraint.addDestination(createVarDeclaration(ElementaryTypes.INT, true, "0..DEST_LIMIT"));
		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertEquals("0..DEST_LIMIT", common.arraySize());
	}

	@Test
	void compatibleTargetRangesArePreserved() {
		final var target = createVarDeclaration(ElementaryTypes.BOOL, true, "0..3");
		final var constraint = new TypeConstraint(target);
		constraint.addDestination(createVarDeclaration(ElementaryTypes.INT, true, "4..7"));
		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("0..3", common.arraySize());
	}

	@Test
	void rejectVariableArrayBoundsUnlessConnectedInOut() {
		final var unconnectedInOut = createInOutVarDeclaration(ElementaryTypes.BOOL, true);
		final var unconnectedConstraint = new TypeConstraint(unconnectedInOut);
		unconnectedConstraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		unconnectedConstraint.addDestination(createVarDeclaration(ElementaryTypes.INT, true, "*"));
		assertNull(unconnectedConstraint.getCommonType());

		final var connectedInOut = createInOutVarDeclaration(ElementaryTypes.BOOL, true);
		final var connection = LibraryElementFactory.eINSTANCE.createDataConnection();
		connection.setSource(createVarDeclaration(ElementaryTypes.BOOL, false));
		connection.setDestination(connectedInOut);
		final var connectedConstraint = new TypeConstraint(connectedInOut);
		connectedConstraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		connectedConstraint.addDestination(createVarDeclaration(ElementaryTypes.INT, true, "*"));
		final var connectedCommon = connectedConstraint.getCommonType();
		assertNotNull(connectedCommon);
		assertEquals("*", connectedCommon.arraySize());
	}

	@Test
	void unconnectedInOutFallsBackFromVariablePreferredArrayBounds() {
		final var constraint = new TypeConstraint(createInOutVarDeclaration(GenericTypes.ANY_INT, true, "*"));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		constraint.addDestination(createVarDeclaration(GenericTypes.ANY_INT, true, "0..3"));

		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("0..3", common.arraySize());
	}

	@Test
	void connectedInOutKeepsVariablePreferredArrayBounds() {
		final var target = createInOutVarDeclaration(GenericTypes.ANY_INT, true, "*");
		final var connection = LibraryElementFactory.eINSTANCE.createDataConnection();
		connection.setSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		connection.setDestination(target);
		final var constraint = new TypeConstraint(target);
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		constraint.addDestination(createVarDeclaration(GenericTypes.ANY_INT, true, "0..3"));

		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("*", common.arraySize());
	}

	@Test
	void incompatiblePreferredArrayBoundsFallBackToCandidateBounds() {
		final var target = createVarDeclaration(GenericTypes.ANY_INT, true, "0..3,0..3");
		final var constraint = new TypeConstraint(target);
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "0..3"));
		constraint.addDestination(createVarDeclaration(GenericTypes.ANY_INT, true, "0..3"));

		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("0..3", common.arraySize());
	}

	@Test
	void concreteArrayTypeFallsBackToFixedBoundWhenVariableBoundsCannotBeAssigned() {
		final var fb = LibraryElementFactory.eINSTANCE.createFB();
		final var interfaceList = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final var target = createVarDeclaration(GenericTypes.ANY_INT, true);
		interfaceList.getInputVars().add(target);
		fb.setInterface(interfaceList);

		final var constraint = new TypeConstraint(target);
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		constraint.addDestination(createVarDeclaration(GenericTypes.ANY_INT, true, "0..3"));

		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("0..3", common.arraySize());
	}

	@Test
	void concreteArrayCandidateDoesNotFallBackToGenericScalarCandidate() {
		final var fb = LibraryElementFactory.eINSTANCE.createFB();
		final var interfaceList = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final var target = createVarDeclaration(GenericTypes.ANY_DERIVED, true);
		interfaceList.getInputVars().add(target);
		fb.setInterface(interfaceList);

		final var constraint = new TypeConstraint(target);
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "*"));
		assertNull(constraint.getCommonType());
	}

	@Test
	void nonGenericCandidateWinsOverGenericPreferredType() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, true));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertScalar(ElementaryTypes.INT, constraint);
	}

	@Test
	void nullPreferredFullTypeFallsBackToConcreteBound() {
		final var preferred = createVarDeclaration(ElementaryTypes.BOOL, true, "(");
		assertNull(TypeConstraint.getFullType(preferred));
		final var constraint = new TypeConstraint(preferred);
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertScalar(ElementaryTypes.INT, constraint);
	}

	@Test
	void nonGenericCandidateWinsOverGenericBounds() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, false));
		constraint.addSource(createVarDeclaration(GenericTypes.ANY_NUM, false));
		constraint.addDestination(createVarDeclaration(ElementaryTypes.DINT, true));
		assertScalar(ElementaryTypes.DINT, constraint);
	}

	@Test
	void nonGenericArrayCandidateWinsOverGenericPreferredArray() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, true, "0..3"));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false, "0..3"));
		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("0..3", common.arraySize());
	}

	@Test
	void genericInputSourceRemainsLowerBound() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_NUM, true));
		constraint.addSource(createVarDeclaration(GenericTypes.ANY_INT, false));
		assertScalar(GenericTypes.ANY_NUM, constraint);
	}

	@Test
	void concreteSourceReplacesGenericOutput() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, false));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertScalar(ElementaryTypes.INT, constraint);
	}

	@Test
	void genericOutputMayBeNarrowerThanGenericSource() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, false));
		assertTrue(constraint.isValidSource(createVarDeclaration(GenericTypes.ANY_NUM, false)));
		constraint.addSource(createVarDeclaration(GenericTypes.ANY_NUM, false));
		assertScalar(GenericTypes.ANY_INT, constraint);
	}

	@Test
	void outputValidationUsesSameRuleAsSelection() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, false));
		assertTrue(constraint.isValidSource(createVarDeclaration(ElementaryTypes.INT, false)));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertFalse(constraint.isValidDestination(createVarDeclaration(ElementaryTypes.BOOL, true)));
		assertTrue(constraint.isValidDestination(createVarDeclaration(ElementaryTypes.DINT, true)));
		constraint.addDestination(createVarDeclaration(ElementaryTypes.DINT, true));
		assertScalar(ElementaryTypes.INT, constraint);
		constraint.addDestination(createVarDeclaration(ElementaryTypes.BOOL, true));
		assertNull(constraint.getCommonType());
	}

	@Test
	void genericDestinationAllowsGenericOutput() {
		final var constraint = new TypeConstraint(createVarDeclaration(GenericTypes.ANY_INT, false));
		assertTrue(constraint.isValidDestination(createVarDeclaration(GenericTypes.ANY_INT, true)));
		constraint.addDestination(createVarDeclaration(GenericTypes.ANY_INT, true));
		assertScalar(GenericTypes.ANY_INT, constraint);
		assertTrue(constraint.isValidSource(createVarDeclaration(ElementaryTypes.INT, false)));
		constraint.addSource(createVarDeclaration(ElementaryTypes.INT, false));
		assertScalar(ElementaryTypes.INT, constraint);
	}

	@Test
	void inOutSourceRequiresMutualAssignability() {
		final var constraint = new TypeConstraint(createInOutVarDeclaration(ElementaryTypes.DINT, true));
		constraint.addSource(createInOutVarDeclaration(ElementaryTypes.INT, false));
		assertScalar(ElementaryTypes.INT, constraint);
		assertEquals(Set.of(ElementaryTypes.INT), constraint.getLower());
		assertEquals(Set.of(ElementaryTypes.INT), constraint.getUpper());
		assertFalse(constraint.isValidDestination(createInOutVarDeclaration(ElementaryTypes.DINT, true)));
	}

	@Test
	void inOutDestinationRequiresMutualAssignability() {
		final var constraint = new TypeConstraint(createInOutVarDeclaration(ElementaryTypes.INT, false));
		constraint.addDestination(createInOutVarDeclaration(ElementaryTypes.DINT, true));
		assertScalar(ElementaryTypes.DINT, constraint);
		assertEquals(Set.of(ElementaryTypes.DINT), constraint.getLower());
		assertEquals(Set.of(ElementaryTypes.DINT), constraint.getUpper());
		assertFalse(constraint.isValidSource(createInOutVarDeclaration(ElementaryTypes.INT, false)));
	}

	@Test
	void inOutArraySourceRequiresMutualAssignability() {
		final var constraint = new TypeConstraint(createInOutVarDeclaration(ElementaryTypes.DINT, true, "0..3"));
		constraint.addSource(createInOutVarDeclaration(ElementaryTypes.INT, false, "0..3"));
		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(ElementaryTypes.INT, common.type());
		assertEquals("0..3", common.arraySize());
		assertEquals(constraint.getLower(), constraint.getUpper());
		assertEquals(1, constraint.getLower().size());
	}

	@Test
	void genericInOutDestinationPrefersConcreteSource() {
		final var constraint = new TypeConstraint(createInOutVarDeclaration(GenericTypes.ANY_INT, true));
		constraint.addSource(createInOutVarDeclaration(ElementaryTypes.INT, false));
		assertScalar(ElementaryTypes.INT, constraint);
		assertEquals(Set.of(ElementaryTypes.INT), constraint.getLower());
		assertTrue(constraint.getUpper().isEmpty());
	}

	static void assertScalar(final DataType expected, final TypeConstraint constraint) {
		final var common = constraint.getCommonType();
		assertNotNull(common);
		assertSame(expected, common.type());
		assertNull(common.arraySize());
	}

	static VarDeclaration createVarDeclaration(final DataType type, final boolean input) {
		final var variable = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		variable.setName("dummy");
		variable.setType(type);
		variable.setIsInput(input);
		return variable;
	}

	static VarDeclaration createVarDeclaration(final DataType type, final boolean input, final String arraySize) {
		final var variable = createVarDeclaration(type, input);
		variable.setArraySizeString(arraySize);
		return variable;
	}

	private static VarDeclaration createInOutVarDeclaration(final DataType type, final boolean input) {
		final var interfaceList = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final var variable = createVarDeclaration(type, input);
		interfaceList.getInOutVars().add(variable);
		LibraryElementFactory.eINSTANCE.createFB().setInterface(interfaceList);
		return variable;
	}

	private static VarDeclaration createInOutVarDeclaration(final DataType type, final boolean input,
			final String arraySize) {
		final var interfaceList = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final var variable = createVarDeclaration(type, input, arraySize);
		interfaceList.getInOutVars().add(variable);
		LibraryElementFactory.eINSTANCE.createFB().setInterface(interfaceList);
		return variable;
	}
}
