/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Andrea Zoitl - initial API and implementation and/or initial documentation
 *******************************************************************************/

package org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.phrase;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.phrase.FordiacMacroProcessor.InformationIdentifier;
import org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.phrase.FordiacMacroProcessor.MacroType;
import org.eclipse.fordiac.ide.model.data.AnyDerivedType;
import org.eclipse.fordiac.ide.model.libraryElement.Application;
import org.eclipse.fordiac.ide.model.libraryElement.AutomationSystem;
import org.eclipse.fordiac.ide.model.libraryElement.Device;
import org.eclipse.fordiac.ide.model.libraryElement.FBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.FBType;
import org.eclipse.fordiac.ide.model.libraryElement.INamedElement;
import org.eclipse.fordiac.ide.model.libraryElement.ITypedElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElement;
import org.eclipse.fordiac.ide.model.libraryElement.Resource;
import org.eclipse.fordiac.ide.model.libraryElement.SubApp;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;

public final class FordiacMacroProposalHelper {

	/**
	 * A proposal plus the information whether the user can navigate deeper with
	 * '.'.
	 */
	public record MacroProposal(String name, boolean navigable) {
	}

	private static final int MAX_CONTAINER_DEPTH = 3;

	private FordiacMacroProposalHelper() {
		// Utility class
	}

	/**
	 * Returns all valid next path segments for e.g. "sub:Testee" + ".BlinkySubApp".
	 *
	 * @param resolvedPath the already complete part of the element access (without
	 *                     the trailing partial segment)
	 */
	public static List<MacroProposal> getElementAccessProposals(final String macroPrefix, final String typeName,
			final String resolvedPath, final LibraryElement currentType) {
		final MacroType macroType = MacroType.fromString(macroPrefix);
		if (macroType == null || currentType == null) {
			return Collections.emptyList();
		}

		final LibraryElement root = resolveTargetLibraryElement(macroType, typeName, currentType);
		if (root == null) {
			return Collections.emptyList();
		}

		final EObject scope = FordiacMacroProcessor.resolveElementAccess(root, resolvedPath);
		if (scope == null) {
			return Collections.emptyList(); // broken path -> no proposals (same semantics as the renderer)
		}

		final Map<String, Boolean> children = new HashMap<>();
		collectChildren(scope, children, 0);
		// Type transition fallback: struct members, adapter pins, pins of a typed
		// instance
		if (scope instanceof final ITypedElement typedElement) {
			final LibraryElement type = typedElement.getType();
			if (type != null && type != scope) {
				collectChildren(type, children, 0);
			}
		}

		return children.entrySet().stream().map(e -> new MacroProposal(e.getKey(), e.getValue().booleanValue()))
				.sorted(Comparator.comparing(MacroProposal::name, Collator.getInstance())).toList();
	}

	private static void collectInterfaceElements(final FBType fbType, final Map<String, Boolean> result) {
		if (fbType.getInterfaceList() != null) {
			fbType.getInterfaceList().getAllInterfaceElements().forEach(ie -> putProposal(result, ie));
		}
	}

	private static void collectChildren(final EObject parent, final Map<String, Boolean> result, final int depth) {
		// Fast path for the common IEC 61499 containers (guarantees pins even for typed
		// instances)
		if (parent instanceof final FBType fbType) {
			collectInterfaceElements(fbType, result);
		}

		if (parent instanceof final SubApp subApp && subApp.getSubAppNetwork() != null) {
			subApp.getSubAppNetwork().getNetworkElements().forEach(ne -> putProposal(result, ne));
		}

		// Generic containment walk: FBNetwork elements, internal vars, struct members,
		// constants, ...
		for (final EObject child : parent.eContents()) {
			if (child instanceof final INamedElement named && named.getName() != null && !named.getName().isBlank()) {
				putProposal(result, named);
			} else if (depth < MAX_CONTAINER_DEPTH) {
				// Descend into unnamed structural containers (InterfaceList, FBNetwork, ECC,
				// ...)
				collectChildren(child, result, depth + 1);
			}
		}
	}

	private static void putProposal(final Map<String, Boolean> result, final INamedElement named) {
		final String name = named.getName();
		if (name != null && name.matches("(?:[a-zA-Z]|_[a-zA-Z0-9])(?:_?[a-zA-Z0-9])*")) { //$NON-NLS-1$
			result.putIfAbsent(name, isNavigable(named));
		}
	}

	/** An element is navigable if the user can append another '.' segment to it. */
	private static boolean isNavigable(final EObject element) {
		if (element instanceof FBNetworkElement) {
			return true; // FB and SubApp instances inside an FBNetwork
		}
		if (element instanceof final Application app) {
			return app.getFBNetwork() != null && !app.getFBNetwork().getNetworkElements().isEmpty();
		}
		if (element instanceof final Device device) {
			return !device.getResource().isEmpty() || !device.getVarDeclarations().isEmpty()
					|| device.getType() != null;
		}
		if (element instanceof final Resource resource) {
			return (resource.getFBNetwork() != null && !resource.getFBNetwork().getNetworkElements().isEmpty())
					|| !resource.getVarDeclarations().isEmpty() || resource.getType() != null;
		}
		if (element instanceof final ITypedElement typed) {
			final LibraryElement type = typed.getType();
			return type instanceof AnyDerivedType || type instanceof FBType; // struct members / adapter pins
		}
		return element instanceof FBType || element instanceof AutomationSystem;
	}

	public static List<String> getTypeProposals(final String macroPrefix, final LibraryElement currentType) {
		final MacroType macroType = MacroType.fromString(macroPrefix);
		if (macroType == null || currentType == null) {
			return Collections.emptyList();
		}

		final List<String> proposals = new ArrayList<>();

		// Only propose "THIS" if the edited LibraryElement matches the MacroType!
		if (macroType.matches(currentType)) {
			proposals.add(FordiacMacroProcessor.THIS);
		}

		final TypeLibrary typeLib = currentType.getTypeLibrary();
		if (typeLib != null) {
			final Collator collator = Collator.getInstance();
			macroType.getTypeEntries(typeLib)
					.sorted(Comparator.<TypeEntry>comparingInt(entry -> getTypeEntryPriority(entry, typeLib))
							.thenComparing(TypeEntry::getFullTypeName, collator))
					.map(TypeEntry::getFullTypeName).forEach(proposals::add);
		}
		return proposals;
	}

	private static int getTypeEntryPriority(final TypeEntry entry, final TypeLibrary currentTypeLib) {
		if (entry.getFile() != null && entry.getFile().getProjectRelativePath().segmentCount() > 0) {
			final String topFolder = entry.getFile().getProjectRelativePath().segment(0);
			if (TypeLibraryTags.STANDARD_LIB_FOLDER_NAME.equals(topFolder)) {
				return 2; // Built-in Standard Libraries (eclipse4diac::, iec61131::, iec61499::, ...)
			}
			if (TypeLibraryTags.EXTERNAL_LIB_FOLDER_NAME.equals(topFolder)) {
				return 1; // Custom External Libraries
			}
		}
		if (entry.getTypeLibrary() != currentTypeLib) {
			return 1; // Types from referenced projects
		}
		return 0; // User's own project types ("Type Library", with or without packages)
	}

	public static List<String> getInfoIdentifiers(final String macroPrefix, final String typeName,
			final String elementAccess, final LibraryElement currentType) {
		final MacroType macroType = MacroType.fromString(macroPrefix);
		if (macroType == null || currentType == null) {
			return Collections.emptyList();
		}

		final LibraryElement targetType = resolveTargetLibraryElement(macroType, typeName, currentType);
		final EObject targetElement = FordiacMacroProcessor.resolveElementAccess(targetType, elementAccess);
		if (targetElement == null) {
			return Collections.emptyList();
		}

		return Arrays.stream(InformationIdentifier.values()).filter(info -> isValidInfoIdentifier(info, targetElement))
				.map(InformationIdentifier::getIdentifier).toList();
	}

	private static boolean isValidInfoIdentifier(final InformationIdentifier info, final EObject targetElement) {
		return switch (info) {
		case INTERFACE -> targetElement instanceof FBType;
		case NAME, COMMENT -> targetElement instanceof INamedElement;
		case TYPE -> targetElement instanceof ITypedElement
				|| (targetElement instanceof final LibraryElement libEl && libEl.getTypeEntry() != null);
		case PACKAGE -> targetElement instanceof final LibraryElement libEl && libEl.getTypeEntry() != null
				&& !libEl.getTypeEntry().getPackageName().isBlank();
		case URL, ELEMENT -> true;
		};
	}

	public static LibraryElement resolveTargetLibraryElement(final MacroType macroType, final String typeName,
			final LibraryElement currentType) {
		if (FordiacMacroProcessor.THIS.equalsIgnoreCase(typeName)) {
			return macroType.matches(currentType) ? currentType : null;
		}
		final TypeLibrary typeLib = currentType.getTypeLibrary();
		if (typeLib != null) {
			final LibraryElement resolved = macroType.getLibraryElementFromTypeLibrary(typeLib, typeName);
			if (macroType.matches(resolved)) {
				return resolved;
			}
		}
		return null;
	}

}
