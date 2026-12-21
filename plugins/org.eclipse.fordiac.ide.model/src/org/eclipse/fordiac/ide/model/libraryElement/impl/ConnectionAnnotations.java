/*******************************************************************************
 * Copyright (c) 2023, 2025 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Melik Merkumians - initial API and implementation and/or initial documentation
 *******************************************************************************/

package org.eclipse.fordiac.ide.model.libraryElement.impl;

import static org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.GenericTypes.isAnyType;

import java.text.MessageFormat;
import java.util.Map;
import java.util.SequencedSet;
import java.util.stream.Collectors;

import org.eclipse.emf.common.util.BasicDiagnostic;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.LibraryElementTags;
import org.eclipse.fordiac.ide.model.Messages;
import org.eclipse.fordiac.ide.model.data.AnyStringType;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.GenericTypes;
import org.eclipse.fordiac.ide.model.datatype.helper.InternalAttributeDeclarations;
import org.eclipse.fordiac.ide.model.errormarker.FordiacMarkerHelper;
import org.eclipse.fordiac.ide.model.helpers.PackageNameHelper;
import org.eclipse.fordiac.ide.model.helpers.VarInOutHelper;
import org.eclipse.fordiac.ide.model.libraryElement.BlockFBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.Connection;
import org.eclipse.fordiac.ide.model.libraryElement.ErrorMarkerFBNElement;
import org.eclipse.fordiac.ide.model.libraryElement.ErrorMarkerInterface;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.INamedElement;
import org.eclipse.fordiac.ide.model.libraryElement.InterfaceList;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.util.LibraryElementValidator;
import org.eclipse.fordiac.ide.model.typelibrary.EventTypeLibrary;
import org.eclipse.fordiac.ide.model.validation.LinkConstraints;

public class ConnectionAnnotations {

	public static BlockFBNetworkElement getSourceElement(final Connection c) {
		return (null != c.getSource()) ? c.getSource().getBlockFBNetworkElement() : null;
	}

	public static BlockFBNetworkElement getDestinationElement(final Connection c) {
		return (null != c.getDestination()) ? c.getDestination().getBlockFBNetworkElement() : null;
	}

	public static boolean validateMissingSource(final Connection connection, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		if (connection.getSourceElement() instanceof final ErrorMarkerFBNElement element) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_MISSING_SOURCE,
						MessageFormat.format(Messages.ConnectionAnnotations_SourceElementMissing, element.getName()),
						FordiacMarkerHelper.getDiagnosticData(connection,
								LibraryElementPackage.Literals.CONNECTION__SOURCE, element.getQualifiedName())));
			}
			return false;
		}
		return true;
	}

	public static boolean validateMissingSourceEndpoint(final Connection connection, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		if (connection.getSource() instanceof final ErrorMarkerInterface endpoint
				&& !isIncomplete(connection.getSourceElement())) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_MISSING_SOURCE_ENDPOINT,
						MessageFormat.format(Messages.ConnectionAnnotations_SourceEndpointMissing, endpoint.getName()),
						FordiacMarkerHelper.getDiagnosticData(connection,
								LibraryElementPackage.Literals.CONNECTION__SOURCE, endpoint.getQualifiedName())));
			}
			return false;
		}
		return true;
	}

	public static boolean validateMissingDestination(final Connection connection, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		if (connection.getDestinationElement() instanceof final ErrorMarkerFBNElement element) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_MISSING_DESTINATION,
						MessageFormat.format(Messages.ConnectionAnnotations_DestinationElementMissing,
								element.getName()),
						FordiacMarkerHelper.getDiagnosticData(connection,
								LibraryElementPackage.Literals.CONNECTION__DESTINATION, element.getQualifiedName())));
			}
			return false;
		}
		return true;
	}

	public static boolean validateMissingDestinationEndpoint(final Connection connection,
			final DiagnosticChain diagnostics, final Map<Object, Object> context) {
		if (connection.getDestination() instanceof final ErrorMarkerInterface endpoint
				&& !isIncomplete(connection.getDestinationElement())) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_MISSING_DESTINATION_ENDPOINT,
						MessageFormat.format(Messages.ConnectionAnnotations_DestinationEndpointMissing,
								endpoint.getName()),
						FordiacMarkerHelper.getDiagnosticData(connection,
								LibraryElementPackage.Literals.CONNECTION__DESTINATION, endpoint.getQualifiedName())));
			}
			return false;
		}
		return true;
	}

	public static boolean validateDuplicate(final Connection connection, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		if (isDuplicateConnection(connection)) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_DUPLICATE,
						MessageFormat.format(Messages.ConnectionAnnotations_DuplicateConnection,
								connection.getSource().getQualifiedName(),
								connection.getDestination().getQualifiedName()),
						FordiacMarkerHelper.getDiagnosticData(connection)));
			}
			return false;
		}
		return true;
	}

	public static boolean validateTypeMismatch(final Connection connection, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		final IInterfaceElement src = connection.getSource();
		final IInterfaceElement dest = connection.getDestination();
		if (isIncomplete(connection) || connection.isNegated()) {
			return true; // ignore incomplete or negated connections
		}
		// basic type check
		if (!LinkConstraints.typeCheck(src, dest)) {
			if (diagnostics != null) {
				diagnostics.add(createTypeMismatchDiagnostic(Messages.ConnectionAnnotations_TypeMismatch, connection));
			}
			return false;
		}
		// extended type check
		if (src instanceof final VarDeclaration srcVar && srcVar.isInOutVar()
				&& dest instanceof final VarDeclaration destVar) { // for InOut connections
			if (!typeCheckInOut(destVar)) {
				if (diagnostics != null) {
					diagnostics.add(createInOutTypeMismatchDiagnostic(Messages.ConnectionAnnotations_TypeMismatchInOut,
							connection));
				}
				return false;
			}
		} else if (!dest.isIsInput()) { // for internal to interface (or interface to interface) connections
			if (!typeCheckIn2If(src, dest)) {
				if (diagnostics != null) {
					diagnostics.add(
							createTypeMismatchDiagnostic(Messages.ConnectionAnnotations_TypeMismatchIn2If, connection));
				}
				return false;
			}
		} else if (src.isIsInput()) { // for interface to internal connections
			if (!typeCheckIf2In(src, dest)) {
				if (diagnostics != null) {
					diagnostics.add(
							createTypeMismatchDiagnostic(Messages.ConnectionAnnotations_TypeMismatchIf2In, connection));
				}
				return false;
			}
		} else if (isAnyType(src.getType()) && isAnyType(dest.getType())) { // for other generic to generic connections
			if (diagnostics != null) {
				diagnostics
						.add(createTypeMismatchDiagnostic(Messages.ConnectionAnnotations_GenericEndpoints, connection));
			}
			return false;
		}
		return true;
	}

	private static boolean typeCheckInOut(final VarDeclaration destination) {
		// check defining source for InOut sources
		// get defining declaration (determines the _actual_ type)
		final VarDeclaration definingVar = VarInOutHelper.getDefiningVarInOutDeclaration(destination);
		if (definingVar == null) { // cannot determine defining source (we have a loop)
			return true; // ignore
		}
		// get the defining and destination types
		final DataType definingType = LinkConstraints.getFullDataType(definingVar);
		final DataType destinationType = LinkConstraints.getFullDataType(destination);
		// check if destination is also an InOut variable
		if (destination.isInOutVar()) {
			// connections between InOut variables must be mutually assignable
			// special exception for generic destination variables, which adapt to the
			// source
			// note that the defining source can never be generic (not well-defined)
			return destinationType.isAssignableFrom(definingType)
					&& (GenericTypes.isAnyType(destinationType) || definingType.isAssignableFrom(destinationType));
		}
		// destination is a simple input (simple type check)
		return destinationType.isAssignableFrom(definingType);
	}

	private static boolean typeCheckIn2If(final IInterfaceElement source, final IInterfaceElement destination) {
		final DataType sourceType = LinkConstraints.getFullDataType(source);
		final DataType destinationType = LinkConstraints.getFullDataType(destination);
		// internal to interface (or interface to interface) connections must be
		// narrower on the interface if generic types are used, particularly connections
		// are not allowed:
		// - from a non-generic internal to a generic interface output
		// - from a narrower generic internal to a wider generic interface output
		if (GenericTypes.isAnyType(destinationType) || EventTypeLibrary.isGenericEventType(destinationType)) {
			return sourceType.isAssignableFrom(destinationType);
		}
		return true; // remainder handled by basic type checks
	}

	private static boolean typeCheckIf2In(final IInterfaceElement source, final IInterfaceElement destination) {
		final DataType sourceType = LinkConstraints.getFullDataType(source);
		final DataType destinationType = LinkConstraints.getFullDataType(destination);
		// interface to internal connections must strictly be assignable, even when
		// generic types are used, particularly connections are not allowed:
		// - from a generic interface to a non-generic internal input
		// - from a wider generic interface to a narrower generic internal input
		return destinationType.isAssignableFrom(sourceType);
	}

	private static BasicDiagnostic createTypeMismatchDiagnostic(final String message, final Connection connection) {
		return new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
				LibraryElementValidator.CONNECTION__VALIDATE_TYPE_MISMATCH, MessageFormat.format(message, //
						connection.getSource().getQualifiedName(), connection.getSource().getFullTypeName(),
						connection.getDestination().getQualifiedName(), connection.getDestination().getFullTypeName()),
				getTypeMismatchDiagnosticData(connection));
	}

	private static BasicDiagnostic createInOutTypeMismatchDiagnostic(final String message,
			final Connection connection) {
		final VarDeclaration destination = (VarDeclaration) connection.getDestination();
		final SequencedSet<VarDeclaration> path = VarInOutHelper.getDefiningVarInOutDeclarationPath(destination);
		final VarDeclaration definingVar = path.removeLast();
		final String pathString = path.stream()
				.map(v -> MessageFormat.format(Messages.ConnectionAnnotations_TypeMismatchInOutIntermediate,
						v.getQualifiedName(), v.getFullTypeName()))
				.collect(Collectors.joining(Messages.ConnectionAnnotations_TypeMismatchInOutSeparator,
						Messages.ConnectionAnnotations_TypeMismatchInOutVia, "")); //$NON-NLS-1$
		return new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
				LibraryElementValidator.CONNECTION__VALIDATE_TYPE_MISMATCH, MessageFormat.format(message, //
						definingVar.getQualifiedName(), definingVar.getFullTypeName(), //
						destination.getQualifiedName(), destination.getFullTypeName(),
						path.isEmpty() ? "" : pathString), //$NON-NLS-1$
				getTypeMismatchDiagnosticData(connection));
	}

	private static Object[] getTypeMismatchDiagnosticData(final Connection connection) {
		return FordiacMarkerHelper.getDiagnosticData(connection, //
				PackageNameHelper.getFullTypeName(connection.getSource().getType()), // source type name
				PackageNameHelper.getFullTypeName(connection.getDestination().getType()), // destination type name
				getContainerClass(connection.getSource()), // source container
				getContainerClass(connection.getDestination()), // destination immediate container
				getImmediateContainerClass(connection.getSource()), // source immediate container
				getImmediateContainerClass(connection.getDestination()) // destination container
		);
	}

	private static String getContainerClass(final IInterfaceElement element) {
		final InterfaceList interfaceList = element.getInterfaceList();
		if (interfaceList == null) {
			return ""; //$NON-NLS-1$
		}
		final EObject container = interfaceList.eContainer();
		if (container == null) {
			return ""; //$NON-NLS-1$
		}
		return EcoreUtil.getURI(container.eClass()).toString();
	}

	private static String getImmediateContainerClass(final IInterfaceElement element) {
		final EObject container = element.eContainer();
		return container != null ? EcoreUtil.getURI(container.eClass()).toString() : ""; //$NON-NLS-1$
	}

	public static boolean validateMappedVarInOutsDoNotCrossResourceBoundaries(final Connection connection,
			final DiagnosticChain diagnostics, final Map<Object, Object> context) {
		final var source = connection.getSource();
		final var destination = connection.getDestination();
		if (isInOutVarOfMappedFB(source) && isInOutVarOfMappedFB(destination)) {
			final var sourceResource = source.getBlockFBNetworkElement().getResource();
			final var destinationResource = destination.getBlockFBNetworkElement().getResource();
			if (sourceResource != destinationResource) { // Error, VarInOut crosses boundaries
				if (diagnostics != null) {
					diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
							LibraryElementValidator.CONNECTION__VALIDATE_MAPPED_VAR_IN_OUTS_DO_NOT_CROSS_RESOURCE_BOUNDARIES,
							Messages.ConnectionValidator_VarInOutConnectionCrossesResourceBoundaries,
							FordiacMarkerHelper.getDiagnosticData(connection)));
				}
				return false;
			}
		}
		return true;
	}

	private static boolean isInOutVarOfMappedFB(final IInterfaceElement ie) {
		return ie instanceof final VarDeclaration varDecl && varDecl.isInOutVar()
				&& ie.getBlockFBNetworkElement() != null && ie.getBlockFBNetworkElement().isMapped();
	}

	public static boolean validateVarInOutArraySizesAreCompatible(final Connection connection,
			final DiagnosticChain diagnostics, final Map<Object, Object> context) {
		if (connection.getDestination() instanceof final VarDeclaration connectionDestinationVar
				&& connectionDestinationVar.isInOutVar()) { // If the destination is a VAR_IN_OUT the source is also one
			final VarDeclaration definingVarDeclaration = VarInOutHelper
					.getDefiningVarInOutDeclaration(connectionDestinationVar);
			if ((definingVarDeclaration != null && definingVarDeclaration.isArray()
					&& connectionDestinationVar.isArray())
					&& !definingVarDeclaration.getArraySize().getValue()
							.equals(connectionDestinationVar.getArraySize().getValue())
					&& !connectionDestinationVar.getArraySize().getValue().contains("*")) { //$NON-NLS-1$
				if (diagnostics != null) {
					diagnostics.add(new BasicDiagnostic(Diagnostic.WARNING, LibraryElementValidator.DIAGNOSTIC_SOURCE,
							LibraryElementValidator.CONNECTION__VALIDATE_VAR_IN_OUT_ARRAY_SIZES_ARE_COMPATIBLE,
							MessageFormat.format(Messages.ConnectionValidator_VarInOutArraySizeMismatch,
									connectionDestinationVar.getFullTypeName(),
									definingVarDeclaration.getFullTypeName()),
							FordiacMarkerHelper.getDiagnosticData(connectionDestinationVar)));
				}
				return false;
			}
		}
		return true;
	}

	public static boolean validateVarInOutStringLengthsMatch(final Connection connection,
			final DiagnosticChain diagnostics, final Map<Object, Object> context) {
		if (connection.getDestination() instanceof final VarDeclaration connectionDestinationVar
				&& connectionDestinationVar.isInOutVar()) { // If the destination is a VAR_IN_OUT the source is also one
			final VarDeclaration definingVarDeclaration = VarInOutHelper
					.getDefiningVarInOutDeclaration(connectionDestinationVar);
			if (definingVarDeclaration != null
					&& definingVarDeclaration.getType() instanceof final AnyStringType sourceType
					&& connectionDestinationVar.getType() instanceof final AnyStringType destinationType
					&& sourceType.getMaxLength() != destinationType.getMaxLength()) {
				if (diagnostics != null) {
					diagnostics.add(new BasicDiagnostic(Diagnostic.WARNING, LibraryElementValidator.DIAGNOSTIC_SOURCE,
							LibraryElementValidator.CONNECTION__VALIDATE_VAR_IN_OUT_STRING_LENGTHS_MATCH,
							MessageFormat.format(Messages.ConnectionValidator_VarInOutStringSizeMismatch,
									Integer.valueOf(destinationType.getMaxLength()),
									Integer.valueOf(sourceType.getMaxLength())),
							FordiacMarkerHelper.getDiagnosticData(connectionDestinationVar)));
				}
				return false;
			}
		}
		return true;
	}

	public static boolean validateVarInOutsAreNotConnectedToOuts(final Connection connection,
			final DiagnosticChain diagnostics, final Map<Object, Object> context) {
		if (connection.getDestination() instanceof final VarDeclaration destinationVar && destinationVar.isInOutVar()
				&& connection.getSource() instanceof final VarDeclaration sourceVar && !sourceVar.isInOutVar()) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_VAR_IN_OUTS_ARE_NOT_CONNECTED_TO_OUTS,
						Messages.ConnectionValidator_OutputsCannotBeConnectedToVarInOuts,
						FordiacMarkerHelper.getDiagnosticData(connection)));
			}
			return false;

		}
		return true;
	}

	public static boolean validateVarInOutConnectionsFormsNoLoop(final Connection connection,
			final DiagnosticChain diagnostics, final Map<Object, Object> context) {
		if (connection.getDestination() instanceof final VarDeclaration destinationVar && destinationVar.isInOutVar()
				&& VarInOutHelper.getDefiningVarInOutDeclaration(destinationVar) == null) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_VAR_IN_OUT_CONNECTIONS_FORMS_NO_LOOP,
						Messages.ConnectionValidator_VarInOutConnectionsIsALoop,
						FordiacMarkerHelper.getDiagnosticData(connection)));
			}
			return false;
		}
		return true;
	}

	private static boolean isDuplicateConnection(final Connection connection) {
		return connection.getSource() != null && connection.getSource().getOutputConnections().stream().anyMatch(
				candidate -> candidate != connection && candidate.getDestination() == connection.getDestination());
	}

	static String getConnectionQualifiedName(final Connection connection) {
		final String sourceName = connection.getSource().getQualifiedName();
		final String destinationName = connection.getDestination().getQualifiedName();
		final INamedElement namedContainer = NamedElementAnnotations.getNamedContainer(connection);
		if (namedContainer != null) {
			final String containerName = namedContainer.getQualifiedName();
			final String sourceRelativeName = NamedElementAnnotations.removeQualifiedNamePrefix(sourceName,
					containerName);
			final String destinationRelativeName = NamedElementAnnotations.removeQualifiedNamePrefix(destinationName,
					containerName);
			return containerName + NamedElementAnnotations.QUALIFIED_NAME_DELIMITER + "(" + sourceRelativeName + "->" //$NON-NLS-1$ //$NON-NLS-2$
					+ destinationRelativeName + ")"; //$NON-NLS-1$
		}
		return "(" + sourceName + "->" + destinationName + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	private ConnectionAnnotations() {
		throw new UnsupportedOperationException("Helper class must not be instantiated"); //$NON-NLS-1$
	}

	public static boolean validateNegatedConnection(final Connection connection, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		if (connection.isNegated() && !connection.supportsNegated() && !isIncomplete(connection)) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.CONNECTION__VALIDATE_NEGATED_CONNECTION,
						Messages.ConnectionValidator_NegatedConnectionIsNotValid,
						FordiacMarkerHelper.getDiagnosticData(connection)));
			}
			return false;
		}
		return true;
	}

	public static void setNegated(final Connection connection, final boolean negated) {
		if (!negated) {
			connection.deleteAttribute(LibraryElementTags.CONNECTION_NEGATED);
		} else {
			setNegated(connection, Boolean.toString(negated));
		}
	}

	private static void setNegated(final Connection connection, final String negated) {
		connection.setAttribute(InternalAttributeDeclarations.NEGATED, negated, ""); //$NON-NLS-1$
	}

	public static boolean isNegated(final Connection connection) {
		final String negatedAttribute = connection.getAttributeValue(LibraryElementTags.CONNECTION_NEGATED);
		return "true".equalsIgnoreCase(negatedAttribute); //$NON-NLS-1$
	}

	public static boolean supportsNegated(final Connection connection) {
		return isPlainBoolVariable(connection.getSource()) && isPlainBoolVariable(connection.getDestination());
	}

	private static boolean isPlainBoolVariable(final IInterfaceElement element) {
		return element instanceof final VarDeclaration varDeclaration && !varDeclaration.isInOutVar()
				&& !varDeclaration.isArray() && ElementaryTypes.BOOL.equals(varDeclaration.getType());
	}

	private static boolean isIncomplete(final Connection connection) {
		return connection.getSource() == null || connection.getSource() instanceof ErrorMarkerInterface
				|| connection.getDestination() == null || connection.getDestination() instanceof ErrorMarkerInterface;
	}

	private static boolean isIncomplete(final BlockFBNetworkElement element) {
		return element instanceof ErrorMarkerFBNElement
				|| (element != null && element.getTypeEntry() != null && element.getTypeEntry().hasError());
	}
}
