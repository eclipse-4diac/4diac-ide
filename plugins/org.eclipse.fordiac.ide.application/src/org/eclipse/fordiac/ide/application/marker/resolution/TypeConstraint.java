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
package org.eclipse.fordiac.ide.application.marker.resolution;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.fordiac.ide.model.data.ArrayType;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.GenericTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.TypeDeclarationParser;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.typelibrary.EventTypeLibrary;

/**
 * A type constraint for an interface element.
 */
public class TypeConstraint {
	private final IInterfaceElement target;
	private final ArrayReference preferred;
	private final boolean input;

	private final Set<ArrayReference> lower = new LinkedHashSet<>();
	private final Set<ArrayReference> upper = new LinkedHashSet<>();

	/**
	 * A base type and its symbolic array size, or a null size for a scalar.
	 */
	public record TypeDeclaration(DataType type, String arraySize) {
		/**
		 * Check whether element matches the full type of the current type declaration
		 *
		 * @param element the element
		 * @return true on match, false otherwise
		 */
		public boolean equalsFullType(final IInterfaceElement element) {
			if (element instanceof final VarDeclaration varDeclaration && varDeclaration.isArray()) {
				if (!Objects.equals(varDeclaration.getArraySizeString(), arraySize)) {
					return false;
				}
			} else if (isArray()) {
				return false;
			}
			return Objects.equals(element.getType(), type);
		}

		/**
		 * Check whether this declaration is an array
		 *
		 * @return true if array, false otherwise
		 */
		public boolean isArray() {
			return arraySize != null;
		}
	}

	/**
	 * A full (array) type and its symbolic array size, or a null size for a scalar.
	 */
	private record ArrayReference(DataType fullType, String arraySize) {
		public boolean isAssignableFrom(final ArrayReference other) {
			return fullType() != null && other.fullType() != null && fullType().isAssignableFrom(other.fullType());
		}

		public boolean isGeneric() {
			return switch (fullType()) {
			case null -> false;
			case final ArrayType arrayType -> TypeConstraint.isGeneric(arrayType.getBaseType());
			case final DataType type -> TypeConstraint.isGeneric(type);
			};
		}
	}

	/**
	 * Create a new type constraint for the provided target element
	 *
	 * @param element The target element
	 */
	public TypeConstraint(final IInterfaceElement element) {
		this.target = element;
		this.preferred = reference(element);
		this.input = element.isIsInput();
	}

	/**
	 * Checks whether the source element is valid when combined with the existing
	 * constraints, without changing them.
	 *
	 * @param element The source element
	 * @return true if valid, false otherwise
	 * @implNote The source type is checked as an upper constraint when it is
	 *           generic and the target element is a (subapp) output to ensure the
	 *           interface uses a narrower type.
	 */
	public boolean isValidSource(final IInterfaceElement element) {
		final ArrayReference reference = reference(element);
		if (reference.fullType() == null) {
			return false;
		}
		if (!input && reference.isGeneric()) {
			return candidates(reference)
					.anyMatch(candidate -> matchesConstraints(candidate) && reference.isAssignableFrom(candidate));
		}
		return candidates(reference)
				.anyMatch(candidate -> matchesConstraints(candidate) && matchesLower(candidate, reference)
						&& (!requiresMutualInOut(element) || reference.isAssignableFrom(candidate)));
	}

	/**
	 * Add a source element
	 *
	 * @param element The source element, which need not be directly connected to
	 *                the current target element.
	 * @implNote The source type is added as an upper constraint when it is generic
	 *           and the target element is a (subapp) output to ensure the interface
	 *           uses a narrower type.
	 */
	public void addSource(final IInterfaceElement element) {
		final ArrayReference reference = reference(element);
		if (reference.fullType() != null) {
			if (!input && reference.isGeneric()) {
				upper.add(reference);
			} else {
				lower.add(reference);
				if (requiresMutualInOut(element)) {
					upper.add(reference);
				}
			}
		}
	}

	/**
	 * Checks whether the destination element is valid when combined with the
	 * existing constraints, without changing them.
	 *
	 * @param element The destination element
	 * @return true if valid, false otherwise
	 * @apiNote This ignores directly connected generic endpoints, since the
	 *          destination element may not be directly connected.
	 */
	public boolean isValidDestination(final IInterfaceElement element) {
		final ArrayReference reference = reference(element);
		if (reference.fullType() == null) {
			return false;
		}
		return candidates(reference)
				.anyMatch(candidate -> matchesConstraints(candidate) && matchesUpper(candidate, reference)
						&& (!requiresMutualInOut(element) || candidate.isAssignableFrom(reference)));
	}

	/**
	 * Add a destination element
	 *
	 * @param element The destination element, which need not be directly connected
	 *                to the current target element.
	 */
	public void addDestination(final IInterfaceElement element) {
		final ArrayReference reference = reference(element);
		if (reference.fullType() != null) {
			upper.add(reference);
			if (requiresMutualInOut(element)) {
				lower.add(reference);
			}
		}
	}

	private Stream<ArrayReference> candidates() {
		return candidates(null);
	}

	private Stream<ArrayReference> candidates(final ArrayReference reference) {
		return Stream.concat(Stream.of(preferred), Stream.concat(bounds(), Stream.ofNullable(reference)))
				.sorted(Comparator.comparing(ArrayReference::isGeneric));
	}

	private Stream<String> arraySizes(final ArrayReference candidate) {
		return Stream.concat(Stream.of(preferred.arraySize(), candidate.arraySize()),
				bounds().map(ArrayReference::arraySize)).filter(Objects::nonNull).distinct();
	}

	private Stream<ArrayReference> bounds() {
		return input ? Stream.concat(upper.stream(), lower.stream()) : Stream.concat(lower.stream(), upper.stream());
	}

	public TypeDeclaration getCommonType() {
		final ArrayReference candidate = candidates().filter(this::matchesConstraints).findFirst().orElse(null);
		if (candidate == null) {
			return null;
		}
		if (candidate.fullType() instanceof final ArrayType arrayType) {
			final String arraySize = arraySizes(candidate)
					.filter(candidateArraySize -> isCompatibleArraySize(candidateArraySize, arrayType))
					.filter(this::isUsableArraySize).findFirst().orElse(null);
			if (arraySize == null) {
				return null;
			}
			return new TypeDeclaration(arrayType.getBaseType(), arraySize);
		}
		return new TypeDeclaration(candidate.fullType(), null);
	}

	private static boolean isCompatibleArraySize(final String arraySize, final ArrayType arrayType) {
		final DataType type = TypeDeclarationParser.parseTypeDeclaration(GenericTypes.ANY, arraySize);
		return type instanceof final ArrayType parsed
				&& parsed.getSubranges().size() == arrayType.getSubranges().size();
	}

	private boolean isUsableArraySize(final String arraySize) {
		return !(target instanceof final VarDeclaration varDeclaration
				&& TypeDeclarationParser.isVariableArrayBounds(arraySize)
				&& varDeclaration.getBlockFBNetworkElement() != null
				&& (!varDeclaration.isInOutVar() || varDeclaration.getInputConnections().isEmpty()));
	}

	private boolean matchesConstraints(final ArrayReference candidate) {
		return lower.stream().allMatch(bound -> matchesLower(candidate, bound))
				&& upper.stream().allMatch(bound -> matchesUpper(candidate, bound));
	}

	private boolean matchesLower(final ArrayReference candidate, final ArrayReference type) {
		if (!input && candidate.isGeneric()) {
			return type.isAssignableFrom(candidate);
		}
		return candidate.isAssignableFrom(type);
	}

	private static boolean matchesUpper(final ArrayReference candidate, final ArrayReference type) {
		return type.isAssignableFrom(candidate);
	}

	private boolean requiresMutualInOut(final IInterfaceElement element) {
		return isInOut(target) && isInOut(element) && !preferred.isGeneric() && !reference(element).isGeneric();
	}

	/**
	 * Get the target element
	 *
	 * @return the target element
	 */
	public IInterfaceElement getTarget() {
		return target;
	}

	/**
	 * Get the set of lower bounds
	 *
	 * @return lower bounds
	 */
	public Set<DataType> getLower() {
		return lower.stream().map(ArrayReference::fullType).collect(Collectors.toSet());
	}

	/**
	 * Get the set of upper bounds
	 *
	 * @return upper bounds
	 */
	public Set<DataType> getUpper() {
		return upper.stream().map(ArrayReference::fullType).collect(Collectors.toSet());
	}

	private static ArrayReference reference(final IInterfaceElement element) {
		return new ArrayReference(getFullType(element),
				element instanceof final VarDeclaration variable && variable.isArray() ? variable.getArraySizeString()
						: null);
	}

	/**
	 * Get the full (array) type of the provided element
	 *
	 * @param element the element
	 * @return The full (array) type
	 */
	public static DataType getFullType(final IInterfaceElement element) {
		if (element instanceof final VarDeclaration varDeclaration && varDeclaration.isArray()) {
			return TypeDeclarationParser.parseTypeDeclaration(varDeclaration.getType(),
					varDeclaration.getArraySizeString());
		}
		return element != null ? element.getType() : null;
	}

	/**
	 * Check if the provided type is generic
	 *
	 * @param type the type
	 * @return true if generic, false otherwise
	 */
	public static boolean isGeneric(final DataType type) {
		return type != null && (GenericTypes.isAnyType(type) || EventTypeLibrary.isGenericEventType(type));
	}

	private static boolean isInOut(final IInterfaceElement element) {
		return element instanceof final VarDeclaration variable && variable.isInOutVar();
	}
}
