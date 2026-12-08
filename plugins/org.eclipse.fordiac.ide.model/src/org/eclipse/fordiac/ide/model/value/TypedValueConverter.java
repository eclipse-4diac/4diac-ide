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
package org.eclipse.fordiac.ide.model.value;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.MessageFormat;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.fordiac.ide.model.Messages;
import org.eclipse.fordiac.ide.model.data.AnyBitType;
import org.eclipse.fordiac.ide.model.data.AnyCharType;
import org.eclipse.fordiac.ide.model.data.AnyDateType;
import org.eclipse.fordiac.ide.model.data.AnyDurationType;
import org.eclipse.fordiac.ide.model.data.AnyNumType;
import org.eclipse.fordiac.ide.model.data.BoolType;
import org.eclipse.fordiac.ide.model.data.ByteType;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.DateAndTimeType;
import org.eclipse.fordiac.ide.model.data.DateType;
import org.eclipse.fordiac.ide.model.data.DintType;
import org.eclipse.fordiac.ide.model.data.DirectlyDerivedType;
import org.eclipse.fordiac.ide.model.data.DwordType;
import org.eclipse.fordiac.ide.model.data.EnumeratedType;
import org.eclipse.fordiac.ide.model.data.IntType;
import org.eclipse.fordiac.ide.model.data.LdateType;
import org.eclipse.fordiac.ide.model.data.LdtType;
import org.eclipse.fordiac.ide.model.data.LintType;
import org.eclipse.fordiac.ide.model.data.LrealType;
import org.eclipse.fordiac.ide.model.data.LtimeType;
import org.eclipse.fordiac.ide.model.data.LtodType;
import org.eclipse.fordiac.ide.model.data.LwordType;
import org.eclipse.fordiac.ide.model.data.RealType;
import org.eclipse.fordiac.ide.model.data.SintType;
import org.eclipse.fordiac.ide.model.data.TimeOfDayType;
import org.eclipse.fordiac.ide.model.data.TimeType;
import org.eclipse.fordiac.ide.model.data.UdintType;
import org.eclipse.fordiac.ide.model.data.UintType;
import org.eclipse.fordiac.ide.model.data.UlintType;
import org.eclipse.fordiac.ide.model.data.UsintType;
import org.eclipse.fordiac.ide.model.data.WordType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.typelibrary.DataTypeLibrary;

public final class TypedValueConverter implements ValueConverter<Object> {
	public static final TypedValueConverter INSTANCE_TIME = new TypedValueConverter(ElementaryTypes.TIME);
	public static final TypedValueConverter INSTANCE_LTIME = new TypedValueConverter(ElementaryTypes.LTIME);
	public static final TypedValueConverter INSTANCE_DATE = new TypedValueConverter(ElementaryTypes.DATE);
	public static final TypedValueConverter INSTANCE_LDATE = new TypedValueConverter(ElementaryTypes.LDATE);
	public static final TypedValueConverter INSTANCE_TIME_OF_DAY = new TypedValueConverter(ElementaryTypes.TIME_OF_DAY);
	public static final TypedValueConverter INSTANCE_LTIME_OF_DAY = new TypedValueConverter(
			ElementaryTypes.LTIME_OF_DAY);
	public static final TypedValueConverter INSTANCE_DATE_AND_TIME = new TypedValueConverter(
			ElementaryTypes.DATE_AND_TIME);
	public static final TypedValueConverter INSTANCE_LDATE_AND_TIME = new TypedValueConverter(
			ElementaryTypes.LDATE_AND_TIME);

	private static final String TYPE_PREFIX_FORMAT = "%s#%s"; //$NON-NLS-1$
	private static final Pattern TYPE_PREFIX_PATTERN = Pattern.compile("\\G(?:([_a-zA-Z][a-zA-Z_0-9:]*+)#)?"); //$NON-NLS-1$

	private static final String TIME_SHORT_FORM = "T"; //$NON-NLS-1$
	private static final String LTIME_SHORT_FORM = "LT"; //$NON-NLS-1$
	private static final String DATE_SHORT_FORM = "D"; //$NON-NLS-1$
	private static final String LDATE_SHORT_FORM = "LD"; //$NON-NLS-1$
	private static final String TIME_OF_DAY_SHORT_FORM = "TOD"; //$NON-NLS-1$
	private static final String LTIME_OF_DAY_SHORT_FORM = "LTOD"; //$NON-NLS-1$
	private static final String DATE_AND_TIME_SHORT_FORM = "DT"; //$NON-NLS-1$
	private static final String LDATE_AND_TIME_SHORT_FORM = "LDT"; //$NON-NLS-1$

	private static final Map<String, DataType> SHORT_FORM_TRANSLATIONS = Map.of(//
			TIME_SHORT_FORM, ElementaryTypes.TIME, // TIME
			LTIME_SHORT_FORM, ElementaryTypes.LTIME, // LTIME
			DATE_SHORT_FORM, ElementaryTypes.DATE, // DATE
			LDATE_SHORT_FORM, ElementaryTypes.LDATE, // LDATE
			TIME_OF_DAY_SHORT_FORM, ElementaryTypes.TIME_OF_DAY, // TIME_OF_DAY
			LTIME_OF_DAY_SHORT_FORM, ElementaryTypes.LTIME_OF_DAY, // LTIME_OF_DAY
			DATE_AND_TIME_SHORT_FORM, ElementaryTypes.DATE_AND_TIME, // DATE_AND_TIME
			LDATE_AND_TIME_SHORT_FORM, ElementaryTypes.LDATE_AND_TIME // LDATE_AND_TIME
	);

	private final DataType type;
	private final DataTypeLibrary typeLibrary;
	private final boolean strict;

	public TypedValueConverter(final DataType type) {
		this(type, null, false);
	}

	public TypedValueConverter(final DataType type, final boolean strict) {
		this(type, null, strict);
	}

	public TypedValueConverter(final DataType type, final DataTypeLibrary typeLibrary) {
		this(type, typeLibrary, false);
	}

	public TypedValueConverter(final DataType type, final DataTypeLibrary typeLibrary, final boolean strict) {
		this.type = type;
		this.typeLibrary = typeLibrary;
		this.strict = strict;
	}

	@Override
	public Object toValue(final String string) throws IllegalArgumentException {
		return toTypedValue(string).value();
	}

	public TypedValue toTypedValue(final String string) throws IllegalArgumentException {
		final ParsedPrefix parsed = parsePrefix(string);
		final ValueConverter<?> delegate = getValueConverter(parsed.type());
		return new TypedValue(parsed.type(),
				checkValue(parsed.type(), string, delegate.toValue(parsed.value()), strict));
	}

	@Override
	public void validate(final String string) throws IllegalArgumentException {
		final ParsedPrefix parsed = parsePrefix(string);
		final ValueConverter<?> delegate = getValueConverter(parsed.type());
		if (needsValue(parsed.type())) {
			checkValue(parsed.type(), string, delegate.toValue(parsed.value()), strict);
		} else {
			delegate.validate(parsed.value());
		}
	}

	private record ParsedPrefix(DataType type, String value) {
	}

	private ParsedPrefix parsePrefix(final String string) {
		String value = string;
		DataType valueType = type;
		final Matcher matcher = TYPE_PREFIX_PATTERN.matcher(string);
		if (matcher.lookingAt() && matcher.group(1) != null) {
			valueType = getTypeFromPrefix(matcher.group(1));
			if (!type.isAssignableFrom(valueType)) {
				throw new IllegalArgumentException(
						MessageFormat.format(Messages.VALIDATOR_LITERAL_TYPE_INCOMPATIBLE_WITH_INPUT_TYPE,
								valueType.getName(), type.getName()));
			}
			value = string.substring(matcher.end());
		} else if (isTypePrefixRequired(type, strict)) {
			throw new IllegalArgumentException(
					MessageFormat.format(Messages.VALIDATOR_DatatypeRequiresTypeSpecifier, type.getName()));
		}
		return new ParsedPrefix(valueType, value);
	}

	@Override
	public Object toValue(final Scanner scanner)
			throws IllegalArgumentException, NoSuchElementException, IllegalStateException {
		return toTypedValue(scanner).value();
	}

	public TypedValue toTypedValue(final Scanner scanner)
			throws IllegalArgumentException, NoSuchElementException, IllegalStateException {
		final DataType valueType = parsePrefix(scanner);
		final ValueConverter<?> delegate = getValueConverter(valueType);
		return new TypedValue(valueType, checkValue(valueType, "<scanner>", delegate.toValue(scanner), strict)); //$NON-NLS-1$
	}

	@Override
	public void validate(final Scanner scanner)
			throws IllegalArgumentException, NoSuchElementException, IllegalStateException {
		final DataType valueType = parsePrefix(scanner);
		final ValueConverter<?> delegate = getValueConverter(valueType);
		if (needsValue(valueType)) {
			checkValue(valueType, "<scanner>", delegate.toValue(scanner), strict); //$NON-NLS-1$
		} else {
			delegate.validate(scanner);
		}
	}

	protected DataType parsePrefix(final Scanner scanner) {
		DataType valueType = type;
		if (ValueConverter.skipOptional(scanner, TYPE_PREFIX_PATTERN)) {
			valueType = getTypeFromPrefix(scanner.match().group(1));
			if (!type.isAssignableFrom(valueType)) {
				throw new IllegalArgumentException(
						MessageFormat.format(Messages.VALIDATOR_LITERAL_TYPE_INCOMPATIBLE_WITH_INPUT_TYPE,
								valueType.getName(), type.getName()));
			}
		} else if (isTypePrefixRequired(type, strict)) {
			throw new IllegalArgumentException(
					MessageFormat.format(Messages.VALIDATOR_DatatypeRequiresTypeSpecifier, type.getName()));
		}
		return valueType;
	}

	@SuppressWarnings("unchecked")
	@Override
	public String toString(final Object value) {
		final ValueConverter<Object> delegate = (ValueConverter<Object>) getValueConverter(type);
		final String result = delegate.toString(value);
		final String prefix = getPrefixFromType(type);
		if (!prefix.isEmpty()) {
			return String.format(TYPE_PREFIX_FORMAT, prefix, result);
		}
		return result;
	}

	private DataType getTypeFromPrefix(final String prefix) throws IllegalArgumentException {
		DataType result = SHORT_FORM_TRANSLATIONS.get(prefix);
		if (result == null) {
			result = ElementaryTypes.getTypeByName(prefix);
		}
		if (result == null && PackageNameHelper.getFullTypeName(type).equalsIgnoreCase(prefix)) {
			result = type;
		}
		if (result == null && typeLibrary != null) {
			result = typeLibrary.getTypeIfExists(prefix);
		}
		if (result == null) {
			throw new IllegalArgumentException(MessageFormat.format(Messages.VALIDATOR_UNKNOWN_LITERAL_TYPE, prefix));
		}
		return result;
	}

	private static String getPrefixFromType(final DataType type) throws IllegalArgumentException {
		return switch (type) {
		case final TimeType _ -> TIME_SHORT_FORM;
		case final LtimeType _ -> LTIME_SHORT_FORM;
		case final DateType _ -> DATE_SHORT_FORM;
		case final LdateType _ -> LDATE_SHORT_FORM;
		case final TimeOfDayType _ -> TIME_OF_DAY_SHORT_FORM;
		case final LtodType _ -> LTIME_OF_DAY_SHORT_FORM;
		case final DateAndTimeType _ -> DATE_AND_TIME_SHORT_FORM;
		case final LdtType _ -> LDATE_AND_TIME_SHORT_FORM;
		case final DirectlyDerivedType derived -> getPrefixFromType(derived.getBaseType());
		case final EnumeratedType _ -> PackageNameHelper.getFullTypeName(type);
		case null, default -> ""; //$NON-NLS-1$
		};
	}

	private ValueConverter<?> getValueConverter(final DataType type) throws IllegalArgumentException {
		final ValueConverter<?> valueConverter = ValueConverterFactory.createValueConverter(type, strict);
		if (valueConverter == null) {
			throw new IllegalArgumentException(
					MessageFormat.format(Messages.VALIDATOR_TypeNotSupported, type.getName()));
		}
		return valueConverter;
	}

	private static boolean isTypePrefixRequired(final DataType type, final boolean strict) {
		return switch (type) {
		case null -> false;
		case final AnyDurationType _,final AnyDateType _ -> true;
		case final DirectlyDerivedType derivedType -> isTypePrefixRequired(derivedType.getBaseType(), strict);
		case final EnumeratedType _ -> strict;
		default -> IecTypes.GenericTypes.isAnyType(type);
		};
	}

	private static boolean needsValue(final DataType type) {
		return switch (type) {
		case final AnyNumType _,final AnyBitType _,final AnyCharType _ -> true;
		case final DirectlyDerivedType derivedType -> needsValue(derivedType.getBaseType());
		case null, default -> false;
		};
	}

	private static Object checkValue(final DataType type, final String string, final Object value,
			final boolean strict) {
		return switch (type) {
		case final AnyNumType _,final AnyBitType _ when !isNumericValueValid(type, value, strict) ->
			throw new IllegalArgumentException(MessageFormat.format(Messages.VALIDATOR_INVALID_NUMBER_LITERAL, string));
		case final AnyCharType _ when !isCharValueValid(value) -> throw new IllegalArgumentException(
				MessageFormat.format(Messages.TypedValueConverter_InvalidCharacterLiteral, string));
		case final DirectlyDerivedType derivedType -> checkValue(derivedType.getBaseType(), string, value, strict);
		case null, default -> value;
		};
	}

	private static boolean isCharValueValid(final Object value) {
		return switch (value) {
		case final String string -> string.length() == 1;
		case null, default -> false;
		};
	}

	private static boolean isNumericValueValid(final DataType type, final Object value, final boolean strict) {
		return switch (value) {
		case final Boolean _ -> type instanceof BoolType;
		case final Double doubleValue -> isDoubleValueValid(type, doubleValue, strict);
		case final BigDecimal bigDecimal -> isBigDecimalValueValid(type, bigDecimal);
		case final BigInteger bigInteger -> isBigIntegerValueValid(type, bigInteger, strict);
		case null, default -> false;
		};
	}

	private static boolean isDoubleValueValid(final DataType type, final Double value, final boolean strict) {
		return switch (type) {
		case final RealType _ when !strict -> Float.isFinite(value.floatValue()) || value.isInfinite() || value.isNaN();
		case final LrealType _ when !strict -> true;
		case final RealType _ -> Float.isFinite(value.floatValue());
		case final LrealType _ -> Double.isFinite(value.doubleValue());
		case null, default -> false;
		};
	}

	protected static boolean isBigDecimalValueValid(final DataType type, final BigDecimal value) {
		return switch (type) {
		case final RealType _ -> Float.isFinite(value.floatValue());
		case final LrealType _ -> Double.isFinite(value.doubleValue());
		case null, default -> false;
		};
	}

	protected static boolean isBigIntegerValueValid(final DataType type, final BigInteger value, final boolean strict) {
		return switch (type) {
		case final RealType _ when !strict -> Float.isFinite(value.floatValue());
		case final LrealType _ when !strict -> Double.isFinite(value.doubleValue());
		case final SintType _ -> checkRange(value, Byte.MIN_VALUE, Byte.MAX_VALUE);
		case final IntType _ -> checkRange(value, Short.MIN_VALUE, Short.MAX_VALUE);
		case final DintType _ -> checkRange(value, Integer.MIN_VALUE, Integer.MAX_VALUE);
		case final LintType _ -> checkRange(value, Long.MIN_VALUE, Long.MAX_VALUE);
		case final UsintType _ -> checkRangeUnsigned(value, BigInteger.valueOf(0xffL));
		case final UintType _ -> checkRangeUnsigned(value, BigInteger.valueOf(0xffffL));
		case final UdintType _ -> checkRangeUnsigned(value, BigInteger.valueOf(0xffffffffL));
		case final UlintType _ -> checkRangeUnsigned(value, new BigInteger("ffffffffffffffff", 16)); //$NON-NLS-1$
		case final BoolType _ -> checkRangeUnsigned(value, BigInteger.ONE);
		case final ByteType _ -> checkRangeUnsigned(value, BigInteger.valueOf(0xffL));
		case final WordType _ -> checkRangeUnsigned(value, BigInteger.valueOf(0xffffL));
		case final DwordType _ -> checkRangeUnsigned(value, BigInteger.valueOf(0xffffffffL));
		case final LwordType _ -> checkRangeUnsigned(value, new BigInteger("ffffffffffffffff", 16)); //$NON-NLS-1$
		case null, default -> false;
		};
	}

	private static boolean checkRange(final BigInteger value, final long lower, final long upper) {
		return value.compareTo(BigInteger.valueOf(lower)) >= 0 && value.compareTo(BigInteger.valueOf(upper)) <= 0;
	}

	private static boolean checkRangeUnsigned(final BigInteger value, final BigInteger upper) {
		return value.signum() >= 0 && value.compareTo(upper) <= 0;
	}

	@Override
	public String toString() {
		if (strict) {
			return String.format("%s [type=%s, strict]", getClass().getSimpleName(), type.getName()); //$NON-NLS-1$
		}
		return String.format("%s [type=%s]", getClass().getSimpleName(), type.getName()); //$NON-NLS-1$
	}
}
