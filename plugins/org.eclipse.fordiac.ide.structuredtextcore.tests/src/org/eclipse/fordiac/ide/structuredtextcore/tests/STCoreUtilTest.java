/*******************************************************************************
 * Copyright (c) 2024 Martin Erich Jobst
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
package org.eclipse.fordiac.ide.structuredtextcore.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.stream.Stream;

import org.eclipse.fordiac.ide.model.data.DataFactory;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.DirectlyDerivedType;
import org.eclipse.fordiac.ide.model.data.EnumeratedType;
import org.eclipse.fordiac.ide.model.data.EnumeratedValue;
import org.eclipse.fordiac.ide.model.data.StructuredType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.TypeDeclarationParser;
import org.eclipse.fordiac.ide.model.helpers.ArraySizeHelper;
import org.eclipse.fordiac.ide.model.libraryElement.Attribute;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.structuredtextcore.stcore.util.STCoreUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@SuppressWarnings({ "static-method", "nls", "boxing" })
class STCoreUtilTest {

	static Stream<Arguments> simpleValueElementaryArguments() {
		return Stream.of(//
				arguments(ElementaryTypes.INT, "17", true, true), //
				arguments(ElementaryTypes.INT, "INT#16#11", true, true), //
				arguments(ElementaryTypes.INT, "1 + 2", false, false), //
				arguments(ElementaryTypes.INT, "not_a_literal", false, false), //
				arguments(ElementaryTypes.INT, "32768", false, false), //
				arguments(ElementaryTypes.BOOL, "TRUE", true, true), //
				arguments(ElementaryTypes.BOOL, "INT#17", false, false), //
				arguments(ElementaryTypes.REAL, "1.5", true, true), //
				arguments(ElementaryTypes.REAL, "1", true, false), //
				arguments(ElementaryTypes.REAL, "nan", true, false), //
				arguments(ElementaryTypes.REAL, "inf", true, false), //
				arguments(ElementaryTypes.STRING, "'hello'", true, true) //
		);
	}

	@ParameterizedTest
	@MethodSource("simpleValueElementaryArguments")
	void testSimpleValueElementary(final DataType type, final String value, final boolean nonstrict,
			final boolean strict) {
		assertSimpleValue(nonstrict, type, value, false);
		assertSimpleValue(strict, type, value, true);
	}

	@Test
	void testSimpleValueDerived() {
		final DirectlyDerivedType derived = DataFactory.eINSTANCE.createDirectlyDerivedType();
		derived.setName("SmallNumber");
		derived.setBaseType(ElementaryTypes.SINT);
		assertSimpleValue(true, derived, "SmallNumber#17", false);
		assertSimpleValue(true, derived, "SmallNumber#17", true);
		assertSimpleValue(true, derived, "127", false);
		assertSimpleValue(true, derived, "127", true);
		assertSimpleValue(false, derived, "128", false);
		assertSimpleValue(false, derived, "128", true);
		assertSimpleValue(false, derived, "1 + 2", false);
		assertSimpleValue(false, derived, "1 + 2", true);

		final VarDeclaration decl = createVarDeclaration(derived, "[127, -128]");
		ArraySizeHelper.setArraySize(decl, "2");
		assertTrue(STCoreUtil.isSimpleInitialValue(decl, true));
		decl.getValue().setValue("[127, 128]");
		assertFalse(STCoreUtil.isSimpleInitialValue(decl, false));
	}

	@Test
	void testSimpleValueStruct() {
		final StructuredType type = DataFactory.eINSTANCE.createStructuredType();
		type.setName("Record");
		final VarDeclaration member = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		member.setName("a");
		member.setType(ElementaryTypes.INT);
		type.getMemberVariables().add(member);
		assertSimpleValue(true, type, "(a := 17)", false);
		assertSimpleValue(true, type, "(a := 17)", true);
		assertSimpleValue(false, type, "(a := 1 + 2)", false);
		assertSimpleValue(false, type, "(a := 1 + 2)", true);
		assertSimpleValue(false, type, "(missing := 1)", false);
		assertSimpleValue(false, type, "(missing := 1)", true);
	}

	@Test
	void testSimpleValueEnumerated() {
		final EnumeratedType type = DataFactory.eINSTANCE.createEnumeratedType();
		type.setName("Color");
		final EnumeratedValue value = DataFactory.eINSTANCE.createEnumeratedValue();
		value.setName("red");
		type.getEnumeratedValues().add(value);
		assertSimpleValue(true, type, "red", false);
		assertSimpleValue(false, type, "red", true);
		assertSimpleValue(true, type, "Color#red", false);
		assertSimpleValue(true, type, "Color#red", true);
		assertSimpleValue(false, type, "blue", false);
		assertSimpleValue(false, type, "blue", true);
	}

	static Stream<Arguments> simpleValueArrayArguments() {
		return Stream.of(//
				arguments(ElementaryTypes.INT, "[1, 2]", true, true), //
				arguments(ElementaryTypes.INT, "[INT#1, INT#2]", true, true), //
				arguments(ElementaryTypes.INT, "[2(1)]", true, true), //
				arguments(ElementaryTypes.INT, "[1, 2", false, false), //
				arguments(ElementaryTypes.INT, "[1, 2] + [3, 4]", false, false), //
				arguments(ElementaryTypes.INT, "[1, other]", false, false), //
				arguments(ElementaryTypes.INT, "[1, 32768]", false, false), //
				arguments(ElementaryTypes.REAL, "[17.0, 4.0]", true, true), //
				arguments(ElementaryTypes.REAL, "[17, 4.0]", true, false), //
				arguments(ElementaryTypes.REAL, "[other, 4.0]", false, false) //
		);
	}

	@ParameterizedTest
	@MethodSource("simpleValueArrayArguments")
	void testSimpleValueArray(final DataType type, final String value, final boolean nonstrict, final boolean strict) {
		final VarDeclaration decl = createVarDeclaration(type, value);
		ArraySizeHelper.setArraySize(decl, "0..1");
		assertEquals(nonstrict, STCoreUtil.isSimpleInitialValue(decl, false));
		assertEquals(strict, STCoreUtil.isSimpleInitialValue(decl, true));
	}

	@Test
	void testSimpleValueMultiArray() {
		final DataType arrayType = TypeDeclarationParser.parseTypeDeclaration(ElementaryTypes.INT, "0..1, 0..1");
		assertSimpleValue(true, arrayType, "[[1, 2], [3, 4]]", false);
		assertSimpleValue(true, arrayType, "[[1, 2], [3, 4]]", true);
		assertSimpleValue(false, arrayType, "[[1, 2], [3, x]]", false);
		assertSimpleValue(false, arrayType, "[[1, 2], [3, x]]", true);
	}

	@Test
	void testSimpleValueEmptyAndUntyped() {
		final VarDeclaration decl = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		assertTrue(STCoreUtil.isSimpleInitialValue(decl, true));
		decl.setValueString("");
		assertTrue(STCoreUtil.isSimpleInitialValue(decl, false));
		decl.setValueString("1");
		assertFalse(STCoreUtil.isSimpleInitialValue(decl, false));

		final Attribute attr = LibraryElementFactory.eINSTANCE.createAttribute();
		attr.setValue("");
		assertFalse(STCoreUtil.isSimpleAttributeValue(attr, false));
		attr.setType(ElementaryTypes.INT);
		assertTrue(STCoreUtil.isSimpleAttributeValue(attr, true));
		attr.setValue(null);
		assertTrue(STCoreUtil.isSimpleAttributeValue(attr, false));
	}

	private static void assertSimpleValue(final boolean expected, final DataType type, final String value,
			final boolean strict) {
		final VarDeclaration decl = createVarDeclaration(type, value);
		assertEquals(expected, STCoreUtil.isSimpleInitialValue(decl, strict), value);

		final Attribute attr = createAttribute(type, value);
		assertEquals(expected, STCoreUtil.isSimpleAttributeValue(attr, strict), value);
	}

	private static VarDeclaration createVarDeclaration(final DataType type, final String value) {
		final VarDeclaration decl = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		decl.setType(type);
		decl.setValueString(value);
		return decl;
	}

	protected static Attribute createAttribute(final DataType type, final String value) {
		final Attribute attr = LibraryElementFactory.eINSTANCE.createAttribute();
		attr.setType(type);
		attr.setValue(value);
		return attr;
	}
}
