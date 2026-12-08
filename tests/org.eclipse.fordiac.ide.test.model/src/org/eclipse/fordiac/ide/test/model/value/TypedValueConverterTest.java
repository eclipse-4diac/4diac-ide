/*******************************************************************************
 * Copyright (c) 2022, 2024 Martin Erich Jobst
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
package org.eclipse.fordiac.ide.test.model.value;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.ECollections;
import org.eclipse.fordiac.ide.model.data.DataFactory;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.DirectlyDerivedType;
import org.eclipse.fordiac.ide.model.data.EnumeratedType;
import org.eclipse.fordiac.ide.model.data.EnumeratedValue;
import org.eclipse.fordiac.ide.model.data.StructuredType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.GenericTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.TypeDeclarationParser;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.value.TypedValueConverter;
import org.eclipse.fordiac.ide.test.model.typelibrary.DataTypeEntryMock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@SuppressWarnings({ "static-method", "nls" })
class TypedValueConverterTest {

	private static final String TEST_INT = "INT#17";
	private static final String NAME = "4diac IDE";

	private static TypeLibrary typeLibrary;

	@BeforeAll
	static void setupTypeLibrary() {
		typeLibrary = TypeLibraryManager.INSTANCE.getTypeLibrary(null);
	}

	static Stream<Arguments> toValueTest() {
		return Stream.of(//
				arguments("BOOL", Boolean.TRUE, "TRUE"), //
				arguments("BOOL", Boolean.FALSE, "FALSE"), //
				arguments("INT", BigInteger.valueOf(17), "17"), //
				arguments("INT", BigInteger.valueOf(17), "16#11"), //
				arguments("INT", IllegalArgumentException.class, "UNKNOWN#17"), //
				arguments("INT", IllegalArgumentException.class, "INT#"), //
				arguments("INT", IllegalArgumentException.class, "INT##17"), //
				arguments("INT", IllegalArgumentException.class, "INT  #17"), //
				arguments("REAL", BigDecimal.valueOf(3.1415), "3.1415"), //
				arguments("REAL", IllegalArgumentException.class, "3.1415E100"), //
				arguments("LREAL", BigDecimal.valueOf(3.1415), "3.1415"), //
				arguments("LREAL", BigDecimal.valueOf(3.1415e100), "3.1415E100"), //
				arguments("CHAR", "I", "'I'"), //
				arguments("WCHAR", "I", "\"I\""), //
				arguments("CHAR", IllegalArgumentException.class, "'ID'"), //
				arguments("WCHAR", IllegalArgumentException.class, "\"ID\""), //
				arguments("STRING", NAME, "'4diac IDE'"), //
				arguments("WSTRING", NAME, "\"4diac IDE\""), //
				arguments("BOOL", Boolean.TRUE, "BOOL#TRUE"), //
				arguments("BOOL", Boolean.FALSE, "BOOL#FALSE"), //
				arguments("INT", BigInteger.valueOf(17), TEST_INT), //
				arguments("INT", BigInteger.valueOf(17), "INT#16#11"), //
				arguments("REAL", BigDecimal.valueOf(3.1415), "REAL#3.1415"), //
				arguments("REAL", IllegalArgumentException.class, "REAL#3.1415E100"), //
				arguments("LREAL", BigDecimal.valueOf(3.1415), "LREAL#3.1415"), //
				arguments("LREAL", BigDecimal.valueOf(3.1415e100), "LREAL#3.1415E100"), //
				arguments("CHAR", "I", "CHAR#'I'"), //
				arguments("WCHAR", "I", "WCHAR#\"I\""), //
				arguments("CHAR", IllegalArgumentException.class, "CHAR#'ID'"), //
				arguments("WCHAR", IllegalArgumentException.class, "WCHAR#\"ID\""), //
				arguments("STRING", NAME, "STRING#'4diac IDE'"), //
				arguments("WSTRING", NAME, "WSTRING#\"4diac IDE\""), //
				arguments("BOOL", IllegalArgumentException.class, TEST_INT), //
				arguments("TIME", Duration.ofSeconds(17), "T#17s"), //
				arguments("TIME", Duration.ofSeconds(-17), "T#-17s"), //
				arguments("TIME", Duration.ofMinutes(4).plusSeconds(17), "T#4m17s"), //
				arguments("TIME", Duration.ofMinutes(-4).minusSeconds(17), "T#-4m17s"), //
				arguments("TIME", Duration.ofMinutes(4).plusSeconds(17).plusMillis(500), "T#4m17.5s"), //
				arguments("TIME", Duration.ofMinutes(4).plusSeconds(17).plusMillis(500), "T#4m_17.5s"), //
				arguments("TIME", Duration.ofMinutes(-4).minusSeconds(17).minusMillis(500), "T#-4m17.5s"), //
				arguments("TIME", IllegalArgumentException.class, "T#4m-17.0s"), //
				arguments("TIME", IllegalArgumentException.class, "T#4m 17.0s"), //
				arguments("TIME", IllegalArgumentException.class, "T#4m__17.0s"), //
				arguments("TIME", IllegalArgumentException.class, "T#4.0m17.0s"), //
				arguments("TIME", IllegalArgumentException.class, "T#4m17s21"), //
				arguments("TIME", IllegalArgumentException.class, "T#_4m17s"), //
				arguments("TIME", IllegalArgumentException.class, "T#17s4m"), //
				arguments("TIME", IllegalArgumentException.class, "T#1ms2s"), //
				arguments("TIME", IllegalArgumentException.class, "T#1h2d"), //
				arguments("TIME", IllegalArgumentException.class, "T#1s2s"), //
				arguments("TIME", IllegalArgumentException.class, "T#1ms2ms"), //
				arguments("TIME", IllegalArgumentException.class, "T#4_m"), //
				arguments("TIME", IllegalArgumentException.class, "T#17._5s"), //
				arguments("TIME", IllegalArgumentException.class, "T#17_.5s"), //
				arguments("TIME", IllegalArgumentException.class, "T#17.5_s"), //
				arguments("TIME", IllegalArgumentException.class, "T#0.0000000001s"), //
				arguments("TIME", IllegalArgumentException.class, "T#999999999999999999999999d"), //
				arguments("LTIME", Duration.ofSeconds(17), "LT#17s"), //
				arguments("LTIME", Duration.ofSeconds(-17), "LT#-17s"), //
				arguments("LTIME", Duration.ofMinutes(4).plusSeconds(17), "LT#4m17s"), //
				arguments("LTIME", Duration.ofMinutes(-4).minusSeconds(17), "LT#-4m17s"), //
				arguments("LTIME", Duration.ofMinutes(4).plusSeconds(17).plusMillis(500), "LT#4m17.5s"), //
				arguments("LTIME", Duration.ofMinutes(4).plusSeconds(17).plusMillis(500), "LT#4m_17.5s"), //
				arguments("LTIME", Duration.ofMinutes(-4).minusSeconds(17).minusMillis(500), "LT#-4m17.5s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#4m-17.0s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#4m 17.0s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#4m__17.0s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#4.0m17.0s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#4m17s21"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#_4m17s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#17s4m"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#1ms2s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#1h2d"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#1s2s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#1ms2ms"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#4_m"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#17._5s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#17_.5s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#17.5_s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#0.0000000001s"), //
				arguments("LTIME", IllegalArgumentException.class, "LT#999999999999999999999999d"), //
				arguments("DATE", LocalDate.of(2017, 04, 21), "D#2017-04-21"), //
				arguments("LDATE", LocalDate.of(2017, 04, 21), "LD#2017-04-21"), //
				arguments("TIME_OF_DAY", LocalTime.of(21, 04, 17), "TOD#21:04:17"), //
				arguments("LTIME_OF_DAY", LocalTime.of(21, 04, 17), "LTOD#21:04:17"), //
				arguments("DATE_AND_TIME", LocalDateTime.of(2017, 04, 21, 21, 04, 17), "DT#2017-04-21-21:04:17"), //
				arguments("LDATE_AND_TIME", LocalDateTime.of(2017, 04, 21, 21, 04, 17), "LDT#2017-04-21-21:04:17"), //
				arguments("TIME", Duration.ofSeconds(17), "TIME#17s"), //
				arguments("LTIME", Duration.ofSeconds(17), "LTIME#17s"), //
				arguments("DATE", LocalDate.of(2017, 04, 21), "DATE#2017-04-21"), //
				arguments("LDATE", LocalDate.of(2017, 04, 21), "LDATE#2017-04-21"), //
				arguments("TIME_OF_DAY", LocalTime.of(21, 04, 17), "TIME_OF_DAY#21:04:17"), //
				arguments("LTIME_OF_DAY", LocalTime.of(21, 04, 17), "LTIME_OF_DAY#21:04:17"), //
				arguments("DATE_AND_TIME", LocalDateTime.of(2017, 04, 21, 21, 04, 17),
						"DATE_AND_TIME#2017-04-21-21:04:17"), //
				arguments("LDATE_AND_TIME", LocalDateTime.of(2017, 04, 21, 21, 04, 17),
						"LDATE_AND_TIME#2017-04-21-21:04:17"), //
				arguments("TIME", IllegalArgumentException.class, "LTIME#17s"), //
				arguments("TIME", IllegalArgumentException.class, "17s"), //
				arguments("TIME_OF_DAY", LocalTime.of(21, 04, 17, 100000000), "TOD#21:04:17.1"), //
				arguments("LTIME_OF_DAY", LocalTime.of(21, 04, 17, 100000000), "LTOD#21:04:17.1"), //
				arguments("DATE_AND_TIME", LocalDateTime.of(2017, 04, 21, 21, 04, 17, 100000000),
						"DT#2017-04-21-21:04:17.1"), //
				arguments("LDATE_AND_TIME", LocalDateTime.of(2017, 04, 21, 21, 04, 17, 100000000),
						"LDT#2017-04-21-21:04:17.1"), //
				arguments("ANY_INT", BigInteger.valueOf(17), TEST_INT), //
				arguments("ANY_DURATION", Duration.ofSeconds(17), "TIME#17s"), //
				arguments("ANY_STRING", "abc", "STRING#'abc'"), //
				arguments("ANY_INT", IllegalArgumentException.class, "REAL#3.1415"), //
				arguments("ANY_INT", IllegalArgumentException.class, "17"), //
				arguments("ANY_NUM", BigDecimal.valueOf(3.1415), "REAL#3.1415"), //
				arguments("ANY_NUM", IllegalArgumentException.class, "REAL#3.1415E100"), //
				arguments("ANY_NUM", BigDecimal.valueOf(3.1415), "LREAL#3.1415"), //
				arguments("ANY_NUM", BigDecimal.valueOf(3.1415e100), "LREAL#3.1415E100") //
		);
	}

	static Stream<Arguments> toValueStrictTest() {
		return Stream.of(//
				arguments("REAL", IllegalArgumentException.class, "17"), //
				arguments("LREAL", IllegalArgumentException.class, "17"), //
				arguments("REAL", IllegalArgumentException.class, "REAL#17"), //
				arguments("LREAL", IllegalArgumentException.class, "LREAL#17"), //
				arguments("ANY", IllegalArgumentException.class, "REAL#17"), //
				arguments("ANY", IllegalArgumentException.class, "LREAL#17"), //
				arguments("REAL", IllegalArgumentException.class, "nan"), //
				arguments("REAL", IllegalArgumentException.class, "-nan"), //
				arguments("REAL", IllegalArgumentException.class, "inf"), //
				arguments("REAL", IllegalArgumentException.class, "+inf"), //
				arguments("REAL", IllegalArgumentException.class, "-inf"), //
				arguments("REAL", IllegalArgumentException.class, "Infinity"), //
				arguments("REAL", IllegalArgumentException.class, "+Infinity"), //
				arguments("REAL", IllegalArgumentException.class, "-Infinity"), //
				arguments("LREAL", IllegalArgumentException.class, "nan"), //
				arguments("LREAL", IllegalArgumentException.class, "-nan"), //
				arguments("LREAL", IllegalArgumentException.class, "inf"), //
				arguments("LREAL", IllegalArgumentException.class, "+inf"), //
				arguments("LREAL", IllegalArgumentException.class, "-inf"), //
				arguments("LREAL", IllegalArgumentException.class, "Infinity"), //
				arguments("LREAL", IllegalArgumentException.class, "+Infinity"), //
				arguments("LREAL", IllegalArgumentException.class, "-Infinity") //
		);
	}

	@ParameterizedTest
	@MethodSource
	void toValueTest(final String typeName, final Object expected, final String string) {
		final DataType type = typeLibrary.getDataTypeLibrary().getTypeIfExists(typeName);
		assertNotNull(type, "type not found");
		final TypedValueConverter converter = new TypedValueConverter(type);
		assertValue(expected, string, converter);
	}

	@ParameterizedTest
	@MethodSource({ "toValueTest", "toValueStrictTest" })
	void toValueStrictTest(final String typeName, final Object expected, final String string) {
		final DataType type = typeLibrary.getDataTypeLibrary().getTypeIfExists(typeName);
		assertNotNull(type, "type not found");
		final TypedValueConverter converter = new TypedValueConverter(type, true);
		assertValue(expected, string, converter);
	}

	protected void assertValue(final Object expected, final String string, final TypedValueConverter converter) {
		if (expected instanceof final Class<?> expectedClass && Throwable.class.isAssignableFrom(expectedClass)) {
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class), () -> converter.toValue(string));
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class),
					() -> toValueExact(converter, new Scanner(string)));
		} else if (expected instanceof final Iterable<?> expectedIterable) {
			assertIterableEquals(expectedIterable, (Iterable<?>) converter.toValue(string));
			assertIterableEquals(expectedIterable, (Iterable<?>) toValueExact(converter, new Scanner(string)));
		} else {
			assertEquals(expected, converter.toValue(string));
			assertEquals(expected, toValueExact(converter, new Scanner(string)));
		}
	}

	Object toValueExact(final TypedValueConverter converter, final Scanner scanner) {
		final Object result = converter.toValue(scanner);
		// check if there is any remaining scanner input
		if (scanner.findWithinHorizon("(?s).", 0) != null) {
			throw new IllegalArgumentException();
		}
		return result;
	}

	@ParameterizedTest
	@MethodSource("toValueTest")
	void validateTest(final String typeName, final Object expected, final String string) {
		final DataType type = typeLibrary.getDataTypeLibrary().getTypeIfExists(typeName);
		assertNotNull(type, "type not found");
		final TypedValueConverter converter = new TypedValueConverter(type);
		if (expected instanceof final Class<?> expectedClass && Throwable.class.isAssignableFrom(expectedClass)) {
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class), () -> converter.validate(string));
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class),
					() -> validateExact(converter, new Scanner(string)));
		} else {
			assertDoesNotThrow(() -> converter.validate(string));
			assertDoesNotThrow(() -> validateExact(converter, new Scanner(string)));
		}
	}

	void validateExact(final TypedValueConverter converter, final Scanner scanner) {
		converter.validate(scanner);
		// check if there is any remaining scanner input
		if (scanner.findWithinHorizon("(?s).", 0) != null) {
			throw new IllegalArgumentException();
		}
	}

	@Test
	void prefixProbeLeavesFollowingInputForCaller() {
		final TypedValueConverter converter = new TypedValueConverter(ElementaryTypes.BOOL);
		for (final String literal : List.of("TRUE", "BOOL#TRUE")) {
			final Scanner parsing = new Scanner(literal + ",tail");
			assertEquals(Boolean.TRUE, converter.toValue(parsing));
			assertEquals(",tail", parsing.findWithinHorizon(",tail", 0));
			final Scanner validation = new Scanner(literal + ",tail");
			converter.validate(validation);
			assertEquals(",tail", validation.findWithinHorizon(",tail", 0));
		}
	}

	@Test
	void toValueStringArrayTest() {
		final DataType arrayType = TypeDeclarationParser.parseTypeDeclaration(ElementaryTypes.STRING, "0..1");
		assertEquals(List.of("4diac", "IDE"), new TypedValueConverter(arrayType).toValue("['4diac', 'IDE']"));
		assertThrowsExactly(IllegalArgumentException.class,
				() -> new TypedValueConverter(arrayType).toValue("[illegal, 'IDE']"));
	}

	@Test
	void toValueWStringArrayTest() {
		final DataType arrayType = TypeDeclarationParser.parseTypeDeclaration(ElementaryTypes.WSTRING, "0..1");
		assertEquals(List.of("4diac", "IDE"), new TypedValueConverter(arrayType).toValue("[\"4diac\", \"IDE\"]"));
		assertThrowsExactly(IllegalArgumentException.class,
				() -> new TypedValueConverter(arrayType).toValue("[illegal, \"IDE\"]"));
	}

	@Test
	void toValueStrictRealArrayTest() {
		final DataType arrayType = TypeDeclarationParser.parseTypeDeclaration(ElementaryTypes.REAL, "0..1");
		assertEquals(List.of(BigDecimal.valueOf(17.0), BigDecimal.valueOf(4.0)),
				new TypedValueConverter(arrayType).toValue("[17.0, 4.0]"));
		assertEquals(List.of(BigDecimal.valueOf(17.0), BigDecimal.valueOf(4.0)),
				new TypedValueConverter(arrayType, true).toValue("[17.0, 4.0]"));
		assertEquals(List.of(BigDecimal.valueOf(17.0), BigInteger.valueOf(4)),
				new TypedValueConverter(arrayType).toValue("[17.0, 4]"));
		assertThrowsExactly(IllegalArgumentException.class,
				() -> new TypedValueConverter(arrayType, true).toValue("[17.0, 4]"));
	}

	@Test
	void toValueStructTest() {
		final StructuredType structType = DataFactory.eINSTANCE.createStructuredType();
		structType.setName("TestStruct");
		structType.getMemberVariables().add(createVarDeclaration("a", ElementaryTypes.DINT));
		structType.getMemberVariables().add(createVarDeclaration("b", ElementaryTypes.STRING));
		typeLibrary.addTypeEntry(new DataTypeEntryMock(structType, typeLibrary, null));
		assertEquals(Map.of("a", BigInteger.valueOf(17), "b", "test"),
				new TypedValueConverter(structType).toValue("(a:=17,b:='test')"));
		assertEquals(Map.of("a", BigInteger.valueOf(17), "b", "test"),
				new TypedValueConverter(structType).toValue("(a:=DINT#17,b:=STRING#'test')"));
		assertEquals(Map.of("a", BigInteger.valueOf(17), "b", "test"),
				new TypedValueConverter(GenericTypes.ANY, typeLibrary.getDataTypeLibrary())
						.toValue("TestStruct#(a:=17,b:='test')"));
	}

	@Test
	void toValueTimeStructTest() {
		final StructuredType structType = DataFactory.eINSTANCE.createStructuredType();
		structType.setName("TimeTestStruct");
		structType.getMemberVariables().add(createVarDeclaration("a", ElementaryTypes.TIME));
		structType.getMemberVariables().add(createVarDeclaration("b", ElementaryTypes.DATE));
		structType.getMemberVariables().add(createVarDeclaration("c", ElementaryTypes.TIME_OF_DAY));
		structType.getMemberVariables().add(createVarDeclaration("d", ElementaryTypes.DATE_AND_TIME));
		typeLibrary.addTypeEntry(new DataTypeEntryMock(structType, typeLibrary, null));
		assertEquals(Map.of(//
				"a", Duration.ofDays(17).plusMinutes(4).plusSeconds(21), //
				"b", LocalDate.of(2017, 04, 21), //
				"c", LocalTime.of(21, 04, 17), //
				"d", LocalDateTime.of(2017, 04, 21, 21, 04, 17)//
		), new TypedValueConverter(structType)
				.toValue("(a:=T#17d4m21s,b:=D#2017-04-21,c:=TOD#21:04:17,d:=DT#2017-04-21-21:04:17)"));
		assertEquals(Map.of(//
				"a", Duration.ofDays(17).plusMinutes(4).plusSeconds(21), //
				"b", LocalDate.of(2017, 04, 21), //
				"c", LocalTime.of(21, 04, 17), //
				"d", LocalDateTime.of(2017, 04, 21, 21, 04, 17)//
		), new TypedValueConverter(GenericTypes.ANY, typeLibrary.getDataTypeLibrary())
				.toValue("TimeTestStruct#(a:=T#17d4m21s,b:=D#2017-04-21,c:=TOD#21:04:17,d:=DT#2017-04-21-21:04:17)"));
	}

	@Test
	void toValueStringStructTest() {
		final StructuredType structType = DataFactory.eINSTANCE.createStructuredType();
		structType.setName("StringTestStruct");
		structType.getMemberVariables().add(createVarDeclaration("a", ElementaryTypes.STRING));
		structType.getMemberVariables().add(createVarDeclaration("b", ElementaryTypes.STRING));
		typeLibrary.addTypeEntry(new DataTypeEntryMock(structType, typeLibrary, null));
		assertEquals(Map.of("a", "4diac", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:='4diac',b:='IDE')"));
		assertEquals(Map.of("a", "4diac", "b", "IDE"),
				new TypedValueConverter(structType).toValue("StringTestStruct#(a:='4diac',b:='IDE')"));
		assertEquals(Map.of("a", "$$4diac$$", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:='$$$$4diac$$$$',b:='IDE')"));
		assertEquals(Map.of("a", "$'4diac", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:='$$$'4diac',b:='IDE')"));
		assertEquals(Map.of("a", "4diac$", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:='4diac$$',b:='IDE')"));
		assertEquals(Map.of("a", "4diac ", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:='4diac$20',b:='IDE')"));
	}

	@Test
	void toValueWStringStructTest() {
		final StructuredType structType = DataFactory.eINSTANCE.createStructuredType();
		structType.setName("WStringTestStruct");
		structType.getMemberVariables().add(createVarDeclaration("a", ElementaryTypes.WSTRING));
		structType.getMemberVariables().add(createVarDeclaration("b", ElementaryTypes.WSTRING));
		typeLibrary.addTypeEntry(new DataTypeEntryMock(structType, typeLibrary, null));
		assertEquals(Map.of("a", "4diac", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:=\"4diac\",b:=\"IDE\")"));
		assertEquals(Map.of("a", "4diac", "b", "IDE"),
				new TypedValueConverter(structType).toValue("WStringTestStruct#(a:=\"4diac\",b:=\"IDE\")"));
		assertEquals(Map.of("a", "$$4diac$$", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:=\"$$$$4diac$$$$\",b:=\"IDE\")"));
		assertEquals(Map.of("a", "$\"4diac", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:=\"$$$\"4diac\",b:=\"IDE\")"));
		assertEquals(Map.of("a", "4diac$", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:=\"4diac$$\",b:=\"IDE\")"));
		assertEquals(Map.of("a", "4diac ", "b", "IDE"),
				new TypedValueConverter(structType).toValue("(a:=\"4diac$0020\",b:=\"IDE\")"));
	}

	@Test
	void toValueStrictRealStructTest() {
		final StructuredType structType = DataFactory.eINSTANCE.createStructuredType();
		structType.setName("TestStruct");
		structType.getMemberVariables().add(createVarDeclaration("a", ElementaryTypes.LREAL));
		structType.getMemberVariables().add(createVarDeclaration("b", ElementaryTypes.LREAL));
		typeLibrary.addTypeEntry(new DataTypeEntryMock(structType, typeLibrary, null));
		assertEquals(Map.of("a", BigDecimal.valueOf(17.0), "b", BigDecimal.valueOf(4.0)),
				new TypedValueConverter(structType).toValue("(a:=17.0,b:=4.0)"));
		assertEquals(Map.of("a", BigDecimal.valueOf(17.0), "b", BigInteger.valueOf(4)),
				new TypedValueConverter(structType).toValue("(a:=17.0,b:=4)"));
		assertEquals(Map.of("a", BigDecimal.valueOf(17.0), "b", BigDecimal.valueOf(4.0)),
				new TypedValueConverter(structType, true).toValue("(a:=17.0,b:=4.0)"));
		assertThrowsExactly(IllegalArgumentException.class,
				() -> new TypedValueConverter(structType, true).toValue("(a:=17.0,b:=4)"));
	}

	@Test
	void toValueEnumTest() {
		final EnumeratedType enumType = DataFactory.eINSTANCE.createEnumeratedType();
		enumType.setName("TestEnum");
		final EnumeratedValue red = createEnumeratedValue("red");
		final EnumeratedValue blue = createEnumeratedValue("blue");
		final EnumeratedValue green = createEnumeratedValue("green");
		ECollections.setEList(enumType.getEnumeratedValues(), List.of(red, blue, green));
		typeLibrary.addTypeEntry(new DataTypeEntryMock(enumType, typeLibrary, null));
		assertEquals(red, new TypedValueConverter(enumType).toValue("red"));
		assertThrowsExactly(IllegalArgumentException.class,
				() -> new TypedValueConverter(enumType, true).toValue("red"));
		assertEquals(blue, new TypedValueConverter(enumType).toValue("TestEnum#blue"));
		assertEquals(blue, new TypedValueConverter(enumType, true).toValue("TestEnum#blue"));
		assertEquals(green,
				new TypedValueConverter(GenericTypes.ANY, typeLibrary.getDataTypeLibrary()).toValue("TestEnum#green"));
	}

	@Test
	void toValueDerivedTest() {
		final DirectlyDerivedType derivedType = DataFactory.eINSTANCE.createDirectlyDerivedType();
		derivedType.setName("TestDerived");
		derivedType.setBaseType(ElementaryTypes.SINT);
		typeLibrary.addTypeEntry(new DataTypeEntryMock(derivedType, typeLibrary, null));
		assertEquals(BigInteger.valueOf(17), new TypedValueConverter(derivedType).toValue("17"));
		assertThrowsExactly(IllegalArgumentException.class, () -> new TypedValueConverter(derivedType).toValue("1000"));
		derivedType.setBaseType(ElementaryTypes.TIME);
		assertEquals(Duration.ofSeconds(17), new TypedValueConverter(derivedType).toValue("T#17s"));
		assertThrowsExactly(IllegalArgumentException.class, () -> new TypedValueConverter(derivedType).toValue("1s"));
	}

	static Stream<Arguments> derivedDateTimeValues() {
		return Stream.of(//
				arguments(ElementaryTypes.TIME, Duration.ofSeconds(1), "T#1s"), //
				arguments(ElementaryTypes.LTIME, Duration.ofSeconds(1), "LT#1s"), //
				arguments(ElementaryTypes.DATE, LocalDate.of(2017, 4, 21), "D#2017-04-21"), //
				arguments(ElementaryTypes.LDATE, LocalDate.of(2017, 4, 21), "LD#2017-04-21"), //
				arguments(ElementaryTypes.TIME_OF_DAY, LocalTime.of(21, 4, 17), "TOD#21:04:17"), //
				arguments(ElementaryTypes.LTIME_OF_DAY, LocalTime.of(21, 4, 17), "LTOD#21:04:17"), //
				arguments(ElementaryTypes.DATE_AND_TIME, LocalDateTime.of(2017, 4, 21, 21, 4, 17),
						"DT#2017-04-21-21:04:17"), //
				arguments(ElementaryTypes.LDATE_AND_TIME, LocalDateTime.of(2017, 4, 21, 21, 4, 17),
						"LDT#2017-04-21-21:04:17") //
		);
	}

	@ParameterizedTest
	@MethodSource("derivedDateTimeValues")
	void derivedDateTimeSerialization(final DataType baseType, final Object value, final String expected) {
		final DirectlyDerivedType derivedType = DataFactory.eINSTANCE.createDirectlyDerivedType();
		derivedType.setName("Derived" + baseType.getName());
		derivedType.setBaseType(baseType);
		final TypedValueConverter converter = new TypedValueConverter(derivedType);
		assertEquals(expected, converter.toString(value));
		assertEquals(value, converter.toValue(expected));
	}

	public static VarDeclaration createVarDeclaration(final String name, final DataType type) {
		final var result = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		result.setName(name);
		result.setType(type);
		return result;
	}

	public static EnumeratedValue createEnumeratedValue(final String name) {
		final var result = DataFactory.eINSTANCE.createEnumeratedValue();
		result.setName(name);
		return result;
	}
}
