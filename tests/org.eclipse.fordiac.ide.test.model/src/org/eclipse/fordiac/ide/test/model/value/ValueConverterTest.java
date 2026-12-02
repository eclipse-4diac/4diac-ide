/*******************************************************************************
 * Copyright (c) 2022, 2024 Primetals Technologies Austria GmbH
 *                          Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Melik Merkumians
 *     - initial API and implementation and/or initial documentation
 *   Martin Jobst
 *     - added further tests
 *     - refactored tests and added struct test
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.model.value;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.stream.Stream;

import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.value.ArrayValueConverter;
import org.eclipse.fordiac.ide.model.value.NumericValueConverter;
import org.eclipse.fordiac.ide.model.value.StringValueConverter;
import org.eclipse.fordiac.ide.model.value.StructValueConverter;
import org.eclipse.fordiac.ide.model.value.TypedValueConverter;
import org.eclipse.fordiac.ide.model.value.ValueConverter;
import org.eclipse.fordiac.ide.model.value.WStringValueConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@SuppressWarnings({ "static-method", "nls" })
class ValueConverterTest {

	private static final String NAME_BACKSLASH_FRT = "4diac\\f\\r\\tIDE";
	private static final String NAME_BACKSLASHN = "4diac\\nIDE";
	private static final String NAME_DOLLAR = "4diac$IDE";
	private static final String NAME_TWO_DOLLAR = "'4diac$$IDE'";
	private static final String NAME_BACKSLASH = "4diac\"IDE";
	private static final String NAME_ACUTE = "4diac'IDE";

	static Stream<Arguments> toValueTest() {
		return Stream.of(//
				arguments(NumericValueConverter.INSTANCE, Boolean.TRUE, "true"), //
				arguments(NumericValueConverter.INSTANCE, Boolean.FALSE, "false"), //
				arguments(NumericValueConverter.INSTANCE, Boolean.TRUE, "TRUE"), //
				arguments(NumericValueConverter.INSTANCE, Boolean.FALSE, "FALSE"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.NaN), "nan"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(-Double.NaN), "-nan"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.POSITIVE_INFINITY), "inf"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.POSITIVE_INFINITY), "+inf"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.NEGATIVE_INFINITY), "-inf"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.POSITIVE_INFINITY), "Infinity"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.POSITIVE_INFINITY), "+Infinity"), //
				arguments(NumericValueConverter.INSTANCE, Double.valueOf(Double.NEGATIVE_INFINITY), "-Infinity"), //
				arguments(NumericValueConverter.INSTANCE, BigInteger.valueOf(100), "1_00"), //
				arguments(NumericValueConverter.INSTANCE, BigInteger.valueOf(16), "16#10"), //
				arguments(NumericValueConverter.INSTANCE, BigDecimal.valueOf(3.1415), "3.1415"), //
				arguments(NumericValueConverter.INSTANCE, IllegalArgumentException.class, "NoNumber"), //
				arguments(NumericValueConverter.INSTANCE, IllegalArgumentException.class, "1__00"), //
				arguments(NumericValueConverter.INSTANCE, IllegalArgumentException.class, "a1"), //
				arguments(NumericValueConverter.INSTANCE, IllegalArgumentException.class, "trueerror"), //
				arguments(NumericValueConverter.INSTANCE, IllegalArgumentException.class, "17error"), //
				arguments(StringValueConverter.INSTANCE, "", "''"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "\"\""), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, ""), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'\""), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "aa"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'4diac'IDE'"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'4diac$''IDE'"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'4diac'$'IDE'"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'4diac IDE'error"), //
				arguments(StringValueConverter.INSTANCE, IllegalArgumentException.class, "'4diac$XYerror'"), //
				arguments(StringValueConverter.INSTANCE, "abc", "'abc'"), //
				arguments(StringValueConverter.INSTANCE, "17°C", "'17°C'"), //
				arguments(StringValueConverter.INSTANCE, "17°C", "'17$C2$B0C'"), //
				arguments(StringValueConverter.INSTANCE, "21 €", "'21 €'"), //
				arguments(StringValueConverter.INSTANCE, "21 €", "'21 $E2$82$AC'"), //
				arguments(StringValueConverter.INSTANCE, "a \uD83E\uDFC5-figure", "'a \uD83E\uDFC5-figure'"), //
				arguments(StringValueConverter.INSTANCE, "a \uD83E\uDFC5-figure", "'a $F0$9F$AF$85-figure'"), //
				arguments(StringValueConverter.INSTANCE, NAME_ACUTE, "'4diac$'IDE'"), //
				arguments(StringValueConverter.INSTANCE, NAME_BACKSLASH, "'4diac\"IDE'"), //
				arguments(StringValueConverter.INSTANCE, NAME_DOLLAR, NAME_TWO_DOLLAR), //
				arguments(StringValueConverter.INSTANCE, NAME_BACKSLASHN, "'4diac$NIDE'"), //
				arguments(StringValueConverter.INSTANCE, NAME_BACKSLASH_FRT, "'4diac$P$R$TIDE'"), //
				arguments(StringValueConverter.INSTANCE, "4diac IDE", "'4diac$20IDE'"), //
				arguments(StringValueConverter.INSTANCE, "4diac\u000020IDE", "'4diac$0020IDE'"), //
				arguments(WStringValueConverter.INSTANCE, "", "\"\""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "''"), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, ""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"'"), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "aa"), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"4diac\"IDE\""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"4diac\"$\"IDE\""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"4diac$\"\"IDE\""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"4diac IDE\"error"), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"4diac$XYZWerror\""), //
				arguments(WStringValueConverter.INSTANCE, "abc", "\"abc\""), //
				arguments(WStringValueConverter.INSTANCE, "17°C", "\"17°C\""), //
				arguments(WStringValueConverter.INSTANCE, "17°C", "\"17$00B0C\""), //
				arguments(WStringValueConverter.INSTANCE, "21 €", "\"21 €\""), //
				arguments(WStringValueConverter.INSTANCE, "21 €", "\"21 $20AC\""), //
				arguments(WStringValueConverter.INSTANCE, "a \uD83E\uDFC5-figure", "\"a \uD83E\uDFC5-figure\""), //
				arguments(WStringValueConverter.INSTANCE, "a \uD83E\uDFC5-figure", "\"a $D83E$DFC5-figure\""), //
				arguments(WStringValueConverter.INSTANCE, NAME_ACUTE, "\"4diac'IDE\""), //
				arguments(WStringValueConverter.INSTANCE, NAME_BACKSLASH, "\"4diac$\"IDE\""), //
				arguments(WStringValueConverter.INSTANCE, NAME_DOLLAR, "\"4diac$$IDE\""), //
				arguments(WStringValueConverter.INSTANCE, NAME_BACKSLASHN, "\"4diac$NIDE\""), //
				arguments(WStringValueConverter.INSTANCE, NAME_BACKSLASH_FRT, "\"4diac$P$R$TIDE\""), //
				arguments(WStringValueConverter.INSTANCE, "4diac IDE", "\"4diac$0020IDE\""), //
				arguments(WStringValueConverter.INSTANCE, IllegalArgumentException.class, "\"4diac$20IDE\""), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE),
						List.of(BigInteger.valueOf(17), BigInteger.valueOf(4), BigInteger.valueOf(21),
								BigInteger.valueOf(42)),
						"[17,4,21,42]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE),
						List.of(Boolean.TRUE, BigInteger.valueOf(4), BigInteger.valueOf(21),
								BigDecimal.valueOf(3.14159)),
						"[true,4,16#15,3.14159]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE),
						List.of(BigInteger.valueOf(1), BigInteger.valueOf(2), BigInteger.valueOf(3),
								BigInteger.valueOf(1), BigInteger.valueOf(2), BigInteger.valueOf(3)),
						"[2(1,2,3)]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE),
						List.of(BigInteger.valueOf(1), BigInteger.valueOf(1), BigInteger.valueOf(1),
								BigInteger.valueOf(1), BigInteger.valueOf(1), BigInteger.valueOf(1)),
						"[2(3(1))]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE),
						List.of(BigInteger.ONE, BigInteger.TWO, BigInteger.TWO, BigInteger.TWO, BigInteger.valueOf(4),
								BigInteger.ONE, BigInteger.TWO, BigInteger.TWO, BigInteger.TWO, BigInteger.valueOf(4),
								BigInteger.valueOf(5)),
						"[2(1,3(2),4),5]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE),
						List.of(BigInteger.valueOf(16), BigInteger.valueOf(2), BigInteger.valueOf(2),
								BigInteger.valueOf(3)),
						"[16#10, 2 (2), 3]"), //
				arguments(new ArrayValueConverter<>(StringValueConverter.INSTANCE), List.of("abc", "ab,xy", "ab,',xy"),
						"['abc','ab,xy','ab,$',xy']"), //
				arguments(new ArrayValueConverter<>(new TypedValueConverter(ElementaryTypes.TIME)),
						List.of(Duration.ZERO, Duration.ofDays(17).plusMinutes(4).plusSeconds(21)),
						"[T#0ns, T#17d4m21s]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						""), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						""), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"NoArray"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[17,,]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[4"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[17,4]error"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[0(1,2,3)]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[100(0(1,2,3))]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[2(1,)]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[2(1]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[2(1,3(2),4]"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), IllegalArgumentException.class,
						"[2(1)3]"), //
				arguments(
						named("StructValueConverter [NumericValueConverter]",
								new StructValueConverter(_ -> NumericValueConverter.INSTANCE)),
						named("{a=17, b=4}", Map.of("a", BigInteger.valueOf(17), "b", BigInteger.valueOf(4))),
						"(a:=17,b:=4)"), //
				arguments(
						named("StructValueConverter [StringValueConverter]",
								new StructValueConverter(_ -> StringValueConverter.INSTANCE)),
						named("{a=ab,xy, b=ab,',xy}", Map.of("a", "ab,xy", "b", "ab,',xy")),
						"(a:='ab,xy',b:='ab,$',xy')"), //
				arguments(
						named("StructValueConverter [TimeValueConverter]",
								new StructValueConverter(_ -> new TypedValueConverter(ElementaryTypes.TIME))),
						named("{a=T#0ns, b=T#17d4m21.42s}",
								Map.of("a", Duration.ZERO, "b", Duration.ofDays(17).plusMinutes(4).plusSeconds(21))),
						"(a:=T#0ns, b:=T#17d4m21s)"), //
				arguments(
						named("StructValueConverter [ArrayValueConverter [StringValueConverter]]",
								new StructValueConverter(
										_ -> new ArrayValueConverter<>(StringValueConverter.INSTANCE))),
						named("{a=[abc, ab,xy, ab,',xy], b=[test, value]}",
								Map.of("a", List.of("abc", "ab,xy", "ab,',xy"), "b", List.of("test", "value"))),
						"(a:=['abc','ab,xy','ab,$',xy'],b:=['test','value'])"), //
				arguments(
						named("StructValueConverter [NumericValueConverter]",
								new StructValueConverter(_ -> NumericValueConverter.INSTANCE)),
						IllegalArgumentException.class, ""), //
				arguments(
						named("StructValueConverter [NumericValueConverter]",
								new StructValueConverter(_ -> NumericValueConverter.INSTANCE)),
						IllegalArgumentException.class, "(a:=invalid,b:=4)"), //
				arguments(
						named("StructValueConverter [NumericValueConverter]",
								new StructValueConverter(_ -> NumericValueConverter.INSTANCE)),
						IllegalArgumentException.class, "(a:=17,b:=4)error") //
		);
	}

	@ParameterizedTest
	@MethodSource
	void toValueTest(final ValueConverter<?> converter, final Object expected, final String string) {
		if (expected instanceof final Class<?> expectedClass && Throwable.class.isAssignableFrom(expectedClass)) {
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class), () -> converter.toValue(string));
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class), () -> {
				final Scanner scanner = new Scanner(string);
				converter.toValue(scanner);
				if (scanner.hasNext()) { // ensure we parsed entire input
					throw new IllegalArgumentException();
				}
			});
		} else if (expected instanceof final Iterable<?> expectedIterable) {
			assertIterableEquals(expectedIterable, (Iterable<?>) converter.toValue(string));
			assertIterableEquals(expectedIterable, (Iterable<?>) converter.toValue(new Scanner(string)));
		} else if (expected instanceof final String expectedString) {
			assertEquals(expectedString.translateEscapes(), converter.toValue(string));
			assertEquals(expectedString.translateEscapes(), converter.toValue(new Scanner(string)));
		} else {
			assertEquals(expected, converter.toValue(string));
			assertEquals(expected, converter.toValue(new Scanner(string)));
		}
	}

	static Stream<Arguments> validateLargeArray() {
		final ArrayValueConverter<?> converter = new ArrayValueConverter<>(NumericValueConverter.INSTANCE);
		return Stream.of( //
				arguments(converter, Boolean.TRUE, "[1000000000(1)]"), //
				arguments(converter, Boolean.TRUE, "[2147483648(1),18446744073709551616(2)]"), //
				arguments(converter, IllegalArgumentException.class, "[00000000000000000000(1)]"), //
				arguments(converter, IllegalArgumentException.class, "[2147483648(1),bad]"), //
				arguments(converter, IllegalArgumentException.class, "[18446744073709551616(2(1,1)),bad]"), //
				arguments(converter, IllegalArgumentException.class, "[1000000000(1,1,1),bad]"), //
				arguments(converter, IllegalArgumentException.class, "[2000000000(1),2000000000(1),bad]"), //
				arguments(converter, IllegalArgumentException.class, "[1,2(1000000000(1,1,1),bad)]"), //
				arguments(converter, IllegalArgumentException.class, "[1000000000(1000000000(100(1))),bad]"));
	}

	@ParameterizedTest
	@MethodSource({ "toValueTest", "validateLargeArray" })
	void validateTest(final ValueConverter<?> converter, final Object expected, final String string) {
		if (expected instanceof final Class<?> expectedClass && Throwable.class.isAssignableFrom(expectedClass)) {
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class), () -> converter.validate(string));
			assertThrowsExactly(expectedClass.asSubclass(Throwable.class), () -> {
				final Scanner scanner = new Scanner(string);
				converter.validate(scanner);
				if (scanner.hasNext()) { // ensure we parsed entire input
					throw new IllegalArgumentException();
				}
			});
		} else {
			assertDoesNotThrow(() -> converter.validate(string));
			assertDoesNotThrow(() -> converter.validate(new Scanner(string)));
		}
	}

	@Test
	void repeatProbeLeavesFollowingInputForCaller() {
		final ArrayValueConverter<?> converter = new ArrayValueConverter<>(NumericValueConverter.INSTANCE);
		final Scanner parsing = new Scanner("[1,2(3)],tail");
		assertEquals(List.of(BigInteger.ONE, BigInteger.valueOf(3), BigInteger.valueOf(3)), converter.toValue(parsing));
		assertEquals(",tail", parsing.findWithinHorizon(",tail", 0));
		final Scanner validation = new Scanner("[1,2(3)],tail");
		converter.validate(validation);
		assertEquals(",tail", validation.findWithinHorizon(",tail", 0));
	}

	static Stream<Arguments> toStringTest() {
		return Stream.of(//
				arguments(NumericValueConverter.INSTANCE, "TRUE", Boolean.TRUE), //
				arguments(NumericValueConverter.INSTANCE, "FALSE", Boolean.FALSE), //
				arguments(NumericValueConverter.INSTANCE, "NAN", Double.valueOf(Double.NaN)), //
				arguments(NumericValueConverter.INSTANCE, "NAN", Double.valueOf(-Double.NaN)), //
				arguments(NumericValueConverter.INSTANCE, "INFINITY", Double.valueOf(Double.POSITIVE_INFINITY)), //
				arguments(NumericValueConverter.INSTANCE, "-INFINITY", Double.valueOf(Double.NEGATIVE_INFINITY)), //
				arguments(NumericValueConverter.INSTANCE, "100", BigInteger.valueOf(100)), //
				arguments(NumericValueConverter.INSTANCE, "3.1415", BigDecimal.valueOf(3.1415)), //
				arguments(NumericValueConverter.INSTANCE_BYTE, "16#04", BigInteger.valueOf(4)), //
				arguments(NumericValueConverter.INSTANCE_WORD, "16#0011", BigInteger.valueOf(17)), //
				arguments(NumericValueConverter.INSTANCE_DWORD, "16#00000015", BigInteger.valueOf(21)), //
				arguments(NumericValueConverter.INSTANCE_LWORD, "16#000000000000002A", BigInteger.valueOf(42)), //
				arguments(StringValueConverter.INSTANCE, "''", ""), //
				arguments(StringValueConverter.INSTANCE, "'abc'", "abc"), //
				arguments(StringValueConverter.INSTANCE, "'17$C2$B0C'", "17°C"), //
				arguments(StringValueConverter.INSTANCE, "'21 $E2$82$AC'", "21 €"), //
				arguments(StringValueConverter.INSTANCE, "'a $F0$9F$AF$85-figure'", "a \uD83E\uDFC5-figure"), //
				arguments(StringValueConverter.INSTANCE, "'4diac$'IDE'", NAME_ACUTE), //
				arguments(StringValueConverter.INSTANCE, "'4diac\"IDE'", NAME_BACKSLASH), //
				arguments(StringValueConverter.INSTANCE, NAME_TWO_DOLLAR, NAME_DOLLAR), //
				arguments(StringValueConverter.INSTANCE, "'4diac$LIDE'", NAME_BACKSLASHN), //
				arguments(StringValueConverter.INSTANCE, "'4diac$P$R$TIDE'", NAME_BACKSLASH_FRT), //
				arguments(StringValueConverter.INSTANCE, "'4diac$00IDE'", "4diac\u0000IDE"), //
				arguments(WStringValueConverter.INSTANCE, "\"\"", ""), //
				arguments(WStringValueConverter.INSTANCE, "\"abc\"", "abc"), //
				arguments(WStringValueConverter.INSTANCE, "\"17$00B0C\"", "17°C"), //
				arguments(WStringValueConverter.INSTANCE, "\"21 $20AC\"", "21 €"), //
				arguments(WStringValueConverter.INSTANCE, "\"a $D83E$DFC5-figure\"", "a \uD83E\uDFC5-figure"), //
				arguments(WStringValueConverter.INSTANCE, "\"4diac'IDE\"", NAME_ACUTE), //
				arguments(WStringValueConverter.INSTANCE, "\"4diac$\"IDE\"", NAME_BACKSLASH), //
				arguments(WStringValueConverter.INSTANCE, "\"4diac$$IDE\"", NAME_DOLLAR), //
				arguments(WStringValueConverter.INSTANCE, "\"4diac$LIDE\"", NAME_BACKSLASHN), //
				arguments(WStringValueConverter.INSTANCE, "\"4diac$P$R$TIDE\"", NAME_BACKSLASH_FRT), //
				arguments(WStringValueConverter.INSTANCE, "\"4diac$0000IDE\"", "4diac\u0000IDE"), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), "[17, 4, 21, 42]",
						List.of(BigInteger.valueOf(17), BigInteger.valueOf(4), BigInteger.valueOf(21),
								BigInteger.valueOf(42))), //
				arguments(new ArrayValueConverter<>(NumericValueConverter.INSTANCE), "[TRUE, 4, 21, 3.14159]",
						List.of(Boolean.TRUE, BigInteger.valueOf(4), BigInteger.valueOf(21),
								BigDecimal.valueOf(3.14159))), //
				arguments(new ArrayValueConverter<>(new TypedValueConverter(ElementaryTypes.TIME)),
						"[T#0s, T#17d4m21s]",
						List.of(Duration.ZERO, Duration.ofDays(17).plusMinutes(4).plusSeconds(21))), //
				arguments(
						named("StructValueConverter [NumericValueConverter]",
								new StructValueConverter(_ -> NumericValueConverter.INSTANCE)),
						"(a := 17, b := 4)",
						named("{a=17, b=4}", Map.of("a", BigInteger.valueOf(17), "b", BigInteger.valueOf(4)))), //
				arguments(
						named("StructValueConverter [StringValueConverter]",
								new StructValueConverter(_ -> StringValueConverter.INSTANCE)),
						"(a := 'ab,xy', b := 'ab,$',xy')",
						named("{a=ab,xy, b=ab,',xy}", Map.of("a", "ab,xy", "b", "ab,',xy"))), //
				arguments(
						named("StructValueConverter [TimeValueConverter]",
								new StructValueConverter(_ -> new TypedValueConverter(ElementaryTypes.TIME))),
						"(a := T#0s, b := T#17d4m21s)",
						named("{a=T#0ns, b=T#17d4m21s}",
								Map.of("a", Duration.ZERO, "b", Duration.ofDays(17).plusMinutes(4).plusSeconds(21)))), //
				arguments(
						named("StructValueConverter [ArrayValueConverter [StringValueConverter]]",
								new StructValueConverter(
										_ -> new ArrayValueConverter<>(StringValueConverter.INSTANCE))),
						"(a := ['abc', 'ab,xy', 'ab,$',xy'], b := ['test', 'value'])",
						named("{a=[abc, ab,xy, ab,',xy], b=[test, value]}",
								Map.of("a", List.of("abc", "ab,xy", "ab,',xy"), "b", List.of("test", "value"))))//
		);
	}

	@ParameterizedTest
	@MethodSource
	@SuppressWarnings("unchecked")
	<T> void toStringTest(final ValueConverter<? super T> converter, final String expected, final T value) {
		if (value instanceof final String stringValue) {
			assertEquals(expected, converter.toString((T) stringValue.translateEscapes()));
		} else {
			assertEquals(expected, converter.toString(value));
		}
	}
}
