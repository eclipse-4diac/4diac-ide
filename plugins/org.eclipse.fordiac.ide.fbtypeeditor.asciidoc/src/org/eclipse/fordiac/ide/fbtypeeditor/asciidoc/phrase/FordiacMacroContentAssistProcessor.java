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

import java.util.Arrays;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.phrase.FordiacMacroProcessor.MacroType;
import org.eclipse.fordiac.ide.fbtypeeditor.asciidoc.phrase.FordiacMacroProposalHelper.MacroProposal;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElement;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.contentassist.CompletionProposal;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.contentassist.IContentAssistProcessor;
import org.eclipse.jface.text.contentassist.IContextInformation;
import org.eclipse.jface.text.contentassist.IContextInformationValidator;
import org.eclipse.swt.graphics.Point;

public class FordiacMacroContentAssistProcessor implements IContentAssistProcessor {

	private static final String MACRO_TYPES_REGEX = Arrays.stream(MacroType.values()).map(MacroType::getPrefix)
			.collect(Collectors.joining("|")); //$NON-NLS-1$

	// Group 1: MacroType prefix (adp|atp|dtp|fbt|fct|gcf|sub|sys)
	// Group 2: QualifiedName prefix ("THIS" or type name)
	// Group 3: Optional ElementAccess
	// Group 4: Optional InformationIdentifier
	private static final Pattern MACRO_CONTEXT_PATTERN = Pattern
			.compile("(?:^|[^a-zA-Z0-9_])(" + MACRO_TYPES_REGEX + "):([a-zA-Z0-9_:]*)" //$NON-NLS-1$ //$NON-NLS-2$
			// ElementAccess, '[' only as part of '[]'
					+ "((?:\\.(?:%[xbwdl])?[a-zA-Z0-9_]*(?:\\[\\])?)*)" //$NON-NLS-1$
					+ "(?:\\[([a-zA-Z0-9_]*))?$"); //$NON-NLS-1$

	private final IContentAssistProcessor mylynDelegate;
	private final Supplier<LibraryElement> typeSupplier;

	public FordiacMacroContentAssistProcessor(final IContentAssistProcessor mylynDelegate,
			final Supplier<LibraryElement> typeSupplier) {
		this.mylynDelegate = mylynDelegate;
		this.typeSupplier = typeSupplier;
	}

	@Override
	public ICompletionProposal[] computeCompletionProposals(final ITextViewer viewer, final int offset) {
		try {
			final IDocument doc = viewer.getDocument();
			final Point selectedRange = viewer.getSelectedRange();
			// If template variable is currently selected (e.g. "type_name"), start matching
			// at selection start
			final int effectiveOffset = (selectedRange != null && selectedRange.y > 0) ? selectedRange.x : offset;
			final int selectionLength = (selectedRange != null) ? selectedRange.y : 0;

			final IRegion line = doc.getLineInformationOfOffset(effectiveOffset);
			final String linePrefix = doc.get(line.getOffset(), effectiveOffset - line.getOffset());

			final Matcher matcher = MACRO_CONTEXT_PATTERN.matcher(linePrefix);
			if (matcher.find()) {
				final String macroPrefix = matcher.group(1);
				final String typePart = matcher.group(2);
				final String elementAccess = matcher.group(3); // never null, may be ""
				final String infoPart = matcher.group(4);

				// Case 1: inside '[' -> fbt:MyFB[| or sub:Testee.E_SWITCH.EI[type|
				if (infoPart != null) {
					return computeInfoProposals(doc, macroPrefix, typePart, elementAccess, infoPart, effectiveOffset,
							selectionLength);
				}
				// Case 2: inside the element access path -> sub:Testee.| or sub:Testee.Blinky|
				if (!elementAccess.isEmpty()) {
					return computeElementAccessProposals(doc, macroPrefix, typePart, elementAccess, effectiveOffset,
							selectionLength);
				}
				// Case 3: directly after ':' -> sub:| or sub:Tes|
				return computeTypeProposals(doc, macroPrefix, typePart, effectiveOffset, selectionLength);
			}
		} catch (final BadLocationException e) {
			// fall through to the Mylyn delegate
		}

		return mylynDelegate != null ? mylynDelegate.computeCompletionProposals(viewer, offset)
				: new ICompletionProposal[0];
	}

	private ICompletionProposal[] computeElementAccessProposals(final IDocument doc, final String macroPrefix,
			final String typeName, final String elementAccess, final int offset, final int selectionLength) {
		// Split into the already resolved path and the partial segment the user is
		// currently typing
		final int lastDot = elementAccess.lastIndexOf('.');
		final String partial = elementAccess.substring(lastDot + 1);
		final String resolvedPath = elementAccess.substring(0, lastDot); // "" when the dot is the first one

		final Stream<MacroProposal> proposals = FordiacMacroProposalHelper
				.getElementAccessProposals(macroPrefix, typeName, resolvedPath, typeSupplier.get()).stream();
		return createProposals(doc, proposals, partial, offset, selectionLength, '[', "[]"); //$NON-NLS-1$
	}

	private ICompletionProposal[] computeTypeProposals(final IDocument doc, final String macroPrefix,
			final String prefix, final int offset, final int selectionLength) {
		final Stream<MacroProposal> proposals = FordiacMacroProposalHelper
				.getTypeProposals(macroPrefix, typeSupplier.get()).stream().map(type -> new MacroProposal(type, false));
		int trailingLength = selectionLength;
		if (selectionLength == 0) {
			int end = offset + getTrailingIdentifierLength(doc, offset);
			while (hasCharAt(doc, end, ':')) {
				end++;
				end += getTrailingIdentifierLength(doc, end);
			}
			trailingLength = end - offset;
		}
		return createProposals(doc, proposals, prefix, offset, trailingLength, '[', "[]"); //$NON-NLS-1$
	}

	private ICompletionProposal[] computeInfoProposals(final IDocument doc, final String macroPrefix,
			final String typeName, final String elementAccess, final String prefix, final int offset,
			final int selectionLength) {
		final Stream<MacroProposal> proposals = FordiacMacroProposalHelper
				.getInfoIdentifiers(macroPrefix, typeName, elementAccess, typeSupplier.get()).stream()
				.map(info -> new MacroProposal(info, false));
		return createProposals(doc, proposals, prefix, offset, selectionLength, ']', "]"); //$NON-NLS-1$
	}

	private static ICompletionProposal[] createProposals(final IDocument doc, final Stream<MacroProposal> proposals,
			final String prefix, final int offset, final int selectionLength, final char expectedBracket,
			final String bracketSuffix) {
		final int replacementOffset = offset - prefix.length();
		final int trailingLength = (selectionLength > 0) ? selectionLength : getTrailingIdentifierLength(doc, offset);
		final int replacementLength = prefix.length() + trailingLength;
		final String lowerPrefix = prefix.toLowerCase();
		final boolean hasBracket = hasCharAt(doc, replacementOffset + replacementLength, expectedBracket);

		return proposals.filter(p -> p.name().toLowerCase().startsWith(lowerPrefix)).map(p -> {
			final String name = p.name();
			if (p.navigable()) {
				return new CompletionProposal(name, replacementOffset, replacementLength, name.length(), null, name,
						null, null);
			}
			final boolean hasElementAccess = expectedBracket == '['
					&& hasCharAt(doc, replacementOffset + replacementLength, '.');
			final boolean hasArrayAccessor = expectedBracket == '[' && hasBracket
					&& hasCharAt(doc, replacementOffset + replacementLength + 1, ']')
					&& hasCharAt(doc, replacementOffset + replacementLength + 2, '[');
			final String replacement = hasBracket || hasElementAccess ? name : name + bracketSuffix;
			final int checkArrayAccessorOffset = hasArrayAccessor ? 3 : 1;
			final int cursorOffset = hasElementAccess ? 0 : checkArrayAccessorOffset;
			return new CompletionProposal(replacement, replacementOffset, replacementLength,
					name.length() + cursorOffset, null, name, null, null);
		}).toArray(ICompletionProposal[]::new);
	}

	private static int getTrailingIdentifierLength(final IDocument doc, final int offset) {
		int end = offset;
		try {
			final int docLength = doc.getLength();
			while (end < docLength) {
				final char c = doc.getChar(end);
				if (!Character.isLetterOrDigit(c) && c != '_') {
					break;
				}
				end++;
			}
		} catch (final BadLocationException e) {
			// ignore and return what we matched so far
		}
		return end - offset;
	}

	private static boolean hasCharAt(final IDocument doc, final int offset, final char expected) {
		try {
			return offset < doc.getLength() && doc.getChar(offset) == expected;
		} catch (final BadLocationException e) {
			return false;
		}
	}

	@Override
	public char[] getCompletionProposalAutoActivationCharacters() {
		return new char[] { ':', '.', '[' }; // '.' added so the popup opens while navigating the path
	}

	@Override
	public IContextInformation[] computeContextInformation(final ITextViewer viewer, final int offset) {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public char[] getContextInformationAutoActivationCharacters() {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public String getErrorMessage() {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public IContextInformationValidator getContextInformationValidator() {
		// TODO Auto-generated method stub
		return null;
	}

	// Delegate remaining IContentAssistProcessor methods to mylynDelegate
}
