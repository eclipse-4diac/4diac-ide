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
 *   Alois Zoitl - initial API and implementation and/or initial documentation
 *   Andrea Zoitl - Renamed class and updated to support class
 *                  FordiacMacroPatternElement and macros for IEC61499 elements
 *******************************************************************************/
package org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.phrase;

import java.util.stream.Stream;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.data.AnyDerivedType;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterType;
import org.eclipse.fordiac.ide.model.libraryElement.AttributeDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.AutomationSystem;
import org.eclipse.fordiac.ide.model.libraryElement.FBType;
import org.eclipse.fordiac.ide.model.libraryElement.FunctionFBType;
import org.eclipse.fordiac.ide.model.libraryElement.GlobalConstants;
import org.eclipse.fordiac.ide.model.libraryElement.INamedElement;
import org.eclipse.fordiac.ide.model.libraryElement.ITypedElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.SubAppType;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.mylyn.wikitext.parser.Attributes;
import org.eclipse.mylyn.wikitext.parser.DocumentBuilder.BlockType;
import org.eclipse.mylyn.wikitext.parser.DocumentBuilder.SpanType;
import org.eclipse.mylyn.wikitext.parser.LinkAttributes;
import org.eclipse.mylyn.wikitext.parser.markup.PatternBasedElementProcessor;

public class FordiacMacroProcessor extends PatternBasedElementProcessor {

	public static final String TYPE_ENTRY_URI = "fbt-entry://"; //$NON-NLS-1$

	protected static final String THIS = "THIS"; //$NON-NLS-1$

	public enum InformationIdentifier {
		COMMENT("comment"), //$NON-NLS-1$
		ELEMENT("element"), //$NON-NLS-1$
		INTERFACE("interface"), //$NON-NLS-1$
		NAME("name"), //$NON-NLS-1$
		PACKAGE("package"), //$NON-NLS-1$
		TYPE("type"), //$NON-NLS-1$
		URL("url"); //$NON-NLS-1$

		private final String identifier;

		InformationIdentifier(final String identifier) {
			this.identifier = identifier;
		}

		public String getIdentifier() {
			return identifier;
		}

		public static InformationIdentifier fromString(final String identifier) {
			for (final InformationIdentifier info : values()) {
				if (info.identifier.equalsIgnoreCase(identifier)) {
					return info;
				}
			}
			return null;
		}
	}

	private final LibraryElement target;

	public FordiacMacroProcessor(final LibraryElement target) {
		this.target = target;
	}

	String getMacroType() {
		return group(1);
	}

	String getQualifiedName() {
		return group(2);
	}

	String getElementAccess() {
		return group(3);
	}

	String getMacroParams() {
		return group(4);
	}

	// Reconstructs the full identifier path for error messages
	String getIdentifier() {
		final String qName = getQualifiedName();
		final String access = getElementAccess();
		return (access != null) ? qName + access : qName;
	}

	@Override
	public void emit() {
		final EObject targetElement = getTargetElement();
		if (targetElement == null) {
			emitTargetError();
			return;
		}

		final InformationIdentifier info = InformationIdentifier.fromString(getMacroParams());
		if (info == null) {
			emitWrongParamError();
			return;
		}

		switch (info) {
		case COMMENT -> emitTargetComment(targetElement);
		case ELEMENT -> emitTargetElement(targetElement);
		case INTERFACE -> emitInterface(targetElement);
		case NAME -> emitTargetName(targetElement);
		case PACKAGE -> emitTargetPackage(targetElement);
		case TYPE -> emitTargetType(targetElement);
		case URL -> emitTargetUrl(targetElement);
		default -> throw new IllegalArgumentException("Unexpected value: " + info); //$NON-NLS-1$
		}
	}

	private void emitInterface(final EObject targetElement) {
		if (!(targetElement instanceof final FBType fbType)) {
			emitError("Target element does not have an interface!"); //$NON-NLS-1$
			return;
		}
		emitLinkedTextElement("Interface of " + fbType.getName(), targetElement); //$NON-NLS-1$
	}

	private void emitTargetName(final EObject targetElement) {
		if (!(targetElement instanceof final INamedElement namedEl)) {
			emitError("Target element has no name!"); //$NON-NLS-1$
			return;
		}
		emitLinkedTextElement(namedEl.getName(), targetElement);
	}

	private void emitTargetType(final EObject targetElement) {
		if (targetElement instanceof final ITypedElement typedEl) {
			if (typedEl.getType() instanceof AnyDerivedType) {
				emitLinkedTextElement(typedEl.getFullTypeName(), typedEl.getType());
			} else {
				emitTextElement(typedEl.getFullTypeName());
			}
			return;
		}
		if (targetElement instanceof final LibraryElement libEl) {
			emitLinkedTextElement(libEl.getTypeEntry().getFullTypeName(), targetElement);
			return;
		}
		emitError("Target element has no type"); //$NON-NLS-1$
	}

	private void emitTargetPackage(final EObject targetElement) {
		if (!(targetElement instanceof final LibraryElement libEl)) {
			emitError("Target element has no package"); //$NON-NLS-1$
			return;
		}
		emitTextElement(libEl.getTypeEntry().getPackageName());
	}

	private void emitTargetComment(final EObject targetElement) {
		if (!(targetElement instanceof final INamedElement namedEl)) {
			emitError("Target element has no comment"); //$NON-NLS-1$
			return;
		}
		emitTextElement(namedEl.getComment());
	}

	private void emitTargetUrl(final EObject targetElement) {
		emitTextElement(createTargetHref(targetElement));
	}

	private void emitTargetElement(final EObject targetElement) {
		if (targetElement instanceof final INamedElement namedEl) {
			emitTextElement(namedEl.getName());
		} else {
			emitTextElement(targetElement.toString());
		}
	}

	private EObject getTargetElement() {
		final LibraryElement libElement = getLibElement(getQualifiedName());
		if (!isMatchingTarget(getMacroType(), libElement)) {
			return null;
		}
		final String elementAccess = getElementAccess();
		if (elementAccess == null || elementAccess.isEmpty()) {
			return isMatchingTarget(getMacroType(), libElement) ? libElement : null;
		}
		return resolveElementAccess(libElement, elementAccess);
	}

	/**
	 * Resolves an ElementAccess path (e.g. ".BlinkySubApp.E_SWITCH.EI") relative to
	 * a library element.
	 */
	public static EObject resolveElementAccess(final LibraryElement libElement, final String elementAccess) {
		if (libElement == null) {
			return null;
		}
		if (elementAccess == null || elementAccess.isEmpty()) {
			return libElement;
		}
		// Strip the leading '.' to resolve the path
		String subPath = elementAccess.startsWith(".") ? elementAccess.substring(1) : elementAccess; //$NON-NLS-1$
		// Clean off array subscripts '[]' and bit access indicators (e.g., '.%x1')
		subPath = subPath.replace("[]", "").replaceAll("\\.(?:%[xbwdl])?\\d+$", ""); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		return resolvePathSegments(libElement, subPath.split("\\.")); //$NON-NLS-1$
	}

	private static EObject resolvePathSegments(EObject root, final String[] segments) {
		for (final String segment : segments) {
			if (segment.isEmpty()) {
				continue;
			}

			EObject next = null;

			// Step 1: Instance-First Search (handles standard containment, subapps,
			// instances, and pins)
			if (root instanceof final INamedElement namedElement) {
				next = namedElement.findByQualifiedName(segment).findFirst().orElse(null);
			}

			// Step 2: Fallback Type Transition
			if (next == null && root instanceof final ITypedElement typedElement) {
				final LibraryElement type = typedElement.getType();
				if (type != null) {
					next = type.findByQualifiedName(segment).findFirst().orElse(null);
				}
			}

			if (next == null) {
				// Resolution broken: segment does not exist in current scope
				return null;
			}

			root = next;
		}
		return root;
	}

	private LibraryElement getLibElement(final String libElementName) {
		// Use case-insensitive check for THIS
		if (THIS.equalsIgnoreCase(libElementName)) {
			return target; // Return the active editor's element to allow nested path traversal
		}

		final MacroType type = MacroType.fromString(getMacroType());
		if (type == null) {
			return null;
		}
		return type.getLibraryElementFromTypeLibrary(target.getTypeLibrary(), libElementName);
	}

	/**
	 * Type-safe macro verification using standard model element instances.
	 */
	private static boolean isMatchingTarget(final String macroType, final LibraryElement target) {
		if (target == null) {
			return false;
		}
		final MacroType type = MacroType.fromString(macroType);
		return type != null && type.matches(target); // Delegated directly to Enum
	}

	private void emitTargetError() {
		emitError("Couldn't find " + getMacroType() + " macro target element: " + getIdentifier()); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private void emitWrongParamError() {
		emitError("Wrong " + getMacroType() + " macro parameter: " + getMacroParams()); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private void emitError(final String errorMsg) {
		builder.beginBlock(BlockType.WARNING, new Attributes());
		builder.characters(errorMsg);
		builder.endBlock();
	}

	private void emitLinkedTextElement(final String text, final EObject target) {
		final LinkAttributes linkAttributes = new LinkAttributes();
		linkAttributes.setHref(createTargetHref(target));
		builder.beginSpan(SpanType.LINK, linkAttributes);
		emitTextElement(text);
		builder.endSpan();
	}

	protected void emitTextElement(final String text) {
		builder.beginSpan(SpanType.CODE, new Attributes());
		builder.characters(text);
		builder.endSpan();
	}

	private static String createTargetHref(final EObject target) {
		return TYPE_ENTRY_URI + EcoreUtil.getURI(target).toString();
	}

	public enum MacroType {
		ADP("adp") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof AdapterType;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib, final String name) {
				return fromTypeEntry(typeLib.getAdapterTypeEntry(name));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getAdapterTypes();
			}
		},
		ATP("atp") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof AttributeDeclaration;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return fromTypeEntry(typeLib.getAttributeTypeEntry(libElementName));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getAttributeTypes();
			}
		},
		DTP("dtp") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof DataType;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return typeLib.getDataTypeLibrary().getTypeIfExists(libElementName);
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getDataTypeLibrary().getDerivedDataTypes();
			}
		},
		FBT("fbt") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof FBType && !(target instanceof SubAppType)
						&& !(target instanceof FunctionFBType);
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return fromTypeEntry(typeLib.getFBTypeEntry(libElementName));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getFbTypes().filter(
						entry -> !LibraryElementPackage.Literals.FUNCTION_FB_TYPE.equals(entry.getTypeEClass()));
			}
		},
		FCT("fct") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof FunctionFBType;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return fromTypeEntry(typeLib.getFBTypeEntry(libElementName));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getFbTypes()
						.filter(entry -> LibraryElementPackage.Literals.FUNCTION_FB_TYPE.equals(entry.getTypeEClass()));
			}
		},
		GCF("gcf") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof GlobalConstants;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return fromTypeEntry(typeLib.getGlobalConstantsEntry(libElementName));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getGlobalConstants();
			}
		},
		SUB("sub") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof SubAppType;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return fromTypeEntry(typeLib.getSubAppTypeEntry(libElementName));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getSubAppTypes();
			}
		},
		SYS("sys") { //$NON-NLS-1$
			@Override
			public boolean matches(final LibraryElement target) {
				return target instanceof AutomationSystem;
			}

			@Override
			public LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
					final String libElementName) {
				return fromTypeEntry(typeLib.getSystemEntry(libElementName));
			}

			@Override
			public Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib) {
				return typeLib.getSystems();
			}
		};

		private final String prefix;

		public String getPrefix() {
			return prefix;
		}

		MacroType(final String prefix) {
			this.prefix = prefix;
		}

		private static LibraryElement fromTypeEntry(final TypeEntry typeEntry) {
			return (typeEntry != null) ? typeEntry.getType() : null;
		}

		/** Safely resolves a string prefix to its corresponding enum value. */
		public static MacroType fromString(final String prefix) {
			for (final MacroType type : values()) {
				if (type.prefix.equalsIgnoreCase(prefix)) {
					return type;
				}
			}
			return null;
		}

		/** Checks if the target matches this specific macro type. */
		public abstract boolean matches(final LibraryElement target);

		/** Resolves the library element for this macro type. */
		public abstract LibraryElement getLibraryElementFromTypeLibrary(final TypeLibrary typeLib,
				final String libElementName);

		/**
		 * Returns a stream of valid TypeEntries from the TypeLibrary for this macro
		 * type.
		 */
		public abstract Stream<? extends TypeEntry> getTypeEntries(final TypeLibrary typeLib);
	}

}
