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
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.typemanagement.refactoring.rename;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterType;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECState;
import org.eclipse.fordiac.ide.model.libraryElement.BaseFBType;
import org.eclipse.fordiac.ide.model.libraryElement.BasicFBType;
import org.eclipse.fordiac.ide.model.libraryElement.BlockFBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.ContainerVarDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleFBType;
import org.eclipse.fordiac.ide.model.search.types.BlockTypeInstanceSearch;
import org.eclipse.fordiac.ide.model.search.types.DataTypeInstanceSearch;
import org.eclipse.fordiac.ide.model.search.types.ECActionOutputInstanceSearch;
import org.eclipse.fordiac.ide.model.typelibrary.DataTypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.typemanagement.Messages;
import org.eclipse.fordiac.ide.typemanagement.refactoring.ModelEdit;
import org.eclipse.fordiac.ide.typemanagement.refactoring.ModelEditChange;
import org.eclipse.fordiac.ide.typemanagement.refactoring.edit.ECActionOutputModelEdit;
import org.eclipse.ltk.core.refactoring.Change;
import org.eclipse.ltk.core.refactoring.CompositeChange;
import org.eclipse.xtext.ui.refactoring.ui.IRenameElementContext;

@SuppressWarnings("restriction")
public final class RenameElementRefactoringHelper {

	public static Change createRenameChange(final String name, final URI elementURI, final String newName) {
		final List<ModelEdit<?>> instanceModelEdits = new ArrayList<>();
		final List<ModelEdit<?>> typeModelEdits = new ArrayList<>();
		createChildChanges(instanceModelEdits, typeModelEdits, elementURI, newName);
		typeModelEdits.add(new RenameElementModelEdit(MessageFormat
				.format(Messages.RenameElementRefactoringProcessor_RenamePinInType, elementURI.lastSegment()),
				elementURI, newName));
		if (instanceModelEdits.isEmpty()) {
			return ModelEditChange.fromModelEdits(name, typeModelEdits);
		}

		final CompositeChange result = new CompositeChange(name);
		result.add(ModelEditChange.fromModelEdits(name, instanceModelEdits));
		result.add(ModelEditChange.fromModelEdits(name, typeModelEdits));
		return result;
	}

	public static URI getElementURI(final Object element) {
		if (element instanceof final IRenameElementContext context) {
			return isRelevant(context) ? getCanonicalURI(context.getTargetElementURI()) : null;
		}
		return element instanceof final URI uri && uri.hasFragment() ? uri : null;
	}

	public static boolean isRelevant(final IRenameElementContext context) {
		return LibraryElementPackage.Literals.INAMED_ELEMENT.isSuperTypeOf(context.getTargetElementEClass())
				&& (isTypeURI(context.getTargetElementURI()) || isDataTypeURI(context.getTargetElementURI())
						|| isAttributeTypeURI(context.getTargetElementURI()));
	}

	public static URI getCanonicalURI(final URI uri) {
		if (isTypeURI(uri)) {
			return uri.trimFragment().appendFragment("/" + uri.fragment().substring(2)); //$NON-NLS-1$
		}
		return uri;
	}

	private static boolean isTypeURI(final URI uri) {
		return uri != null && uri.hasFragment() && uri.fragment().startsWith("/1"); //$NON-NLS-1$
	}

	private static boolean isDataTypeURI(final URI uri) {
		return TypeLibraryTags.DATA_TYPE_FILE_ENDING.equalsIgnoreCase(uri.fileExtension());
	}

	private static boolean isAttributeTypeURI(final URI uri) {
		return TypeLibraryTags.ATTRIBUTE_TYPE_FILE_ENDING.equalsIgnoreCase(uri.fileExtension());
	}

	private static void createChildChanges(final List<ModelEdit<?>> modelEdits, final List<ModelEdit<?>> typeEdits,
			final URI elementURI, final String newName) {
		final TypeEntry typeEntry = TypeLibraryManager.INSTANCE.getTypeEntryForURI(elementURI);
		if (typeEntry == null) {
			return;
		}

		final List<? extends EObject> result = (typeEntry instanceof final DataTypeEntry dtEntry)
				? DataTypeInstanceSearch.createSearchIncludingDerivedDataTypes(dtEntry).performSearch()
				: new BlockTypeInstanceSearch(typeEntry).performSearch();
		final var eChild = getChildByURI(typeEntry.getType(), elementURI);
		if (eChild instanceof final IInterfaceElement renamedElement) {
			createRenameChanges(modelEdits, newName, result, renamedElement);
			if (eChild instanceof final Event event) {
				if (event.getFBType() instanceof BaseFBType && !event.isIsInput()) {
					createOutputEventChanges(typeEdits, event, newName);
				} else if (event.getFBType() instanceof AdapterType) {
					createAdapterEventChanges(modelEdits, event, newName);
				}
			} else if (eChild instanceof final AdapterDeclaration adapterDeclaration) {
				createAdapterDeclarationChanges(typeEdits, adapterDeclaration, newName);
			}
		}
	}

	protected static void createRenameChanges(final List<ModelEdit<?>> modelEdits, final String newName,
			final List<? extends EObject> result, final IInterfaceElement renamedElement) {
		for (final EObject element : result) {
			final IInterfaceElement instancePin = getInstancePin(element, renamedElement);
			if (instancePin != null) {
				modelEdits.add(new RenameElementModelEdit(
						MessageFormat.format(Messages.RenameElementRefactoringProcessor_RenamePinInInstance,
								renamedElement.getName()),
						EcoreUtil.getURI(instancePin), newName));
			}
		}
	}

	private static void createOutputEventChanges(final List<ModelEdit<?>> edits, final Event event,
			final String newName) {
		if (event.getFBType() instanceof final BasicFBType basicFBType) {
			if (basicFBType.getECC() != null) {
				createOutputEventChanges(edits, event, newName, basicFBType.getECC().getECState());
			}
		} else if (event.getFBType() instanceof final SimpleFBType simpleFBType) {
			createOutputEventChanges(edits, event, newName, simpleFBType.getSimpleECStates());
		}
	}

	protected static void createOutputEventChanges(final List<ModelEdit<?>> edits, final Event event,
			final String newName, final List<? extends BaseECState<?>> states) {
		for (final BaseECState<?> state : states) {
			for (final BaseECAction action : state.getECActions()) {
				if (action.getOutput() == event) {
					edits.add(new ECActionOutputModelEdit(event.getName(), EcoreUtil.getURI(action), newName));
				}
			}
		}
	}

	private static void createAdapterEventChanges(final List<ModelEdit<?>> edits, final Event event,
			final String newName) {
		new ECActionOutputInstanceSearch(event).performSearch().forEach(action -> {
			final String outputName = action.getOutputName();
			edits.add(new ECActionOutputModelEdit(outputName, EcoreUtil.getURI(action),
					outputName.substring(0, outputName.indexOf('.') + 1) + newName));
		});
	}

	private static void createAdapterDeclarationChanges(final List<ModelEdit<?>> edits,
			final AdapterDeclaration adapterDeclaration, final String newName) {
		if (adapterDeclaration.getFBType() instanceof final BasicFBType basicFBType) {
			if (basicFBType.getECC() != null) {
				createAdapterDeclarationChanges(edits, adapterDeclaration, newName, basicFBType.getECC().getECState());
			}
		} else if (adapterDeclaration.getFBType() instanceof final SimpleFBType simpleFBType) {
			createAdapterDeclarationChanges(edits, adapterDeclaration, newName, simpleFBType.getSimpleECStates());
		}
	}

	protected static void createAdapterDeclarationChanges(final List<ModelEdit<?>> edits,
			final AdapterDeclaration adapterDeclaration, final String newName,
			final List<? extends BaseECState<?>> states) {
		for (final BaseECState<?> state : states) {
			for (final BaseECAction action : state.getECActions()) {
				final String outputName = action.getOutputName();
				if (outputName != null) {
					final int separator = outputName.indexOf('.');
					if (separator > 0
							&& outputName.substring(0, separator).equalsIgnoreCase(adapterDeclaration.getName())) {
						edits.add(new ECActionOutputModelEdit(adapterDeclaration.getName(), EcoreUtil.getURI(action),
								newName + outputName.substring(separator)));
					}
				}
			}
		}
	}

	private static IInterfaceElement getInstancePin(final EObject element, final IInterfaceElement renamedElement) {
		if (element instanceof final ContainerVarDeclaration container
				&& container.getBlockFBNetworkElement() != null) {
			return container.getCachedMember(renamedElement.getBlockRelativePath(), false);
		}
		if (element instanceof final BlockFBNetworkElement block) {
			return block.getInterface().getInterfaceElement(renamedElement);
		}
		return null;
	}

	private static EObject getChildByURI(final EObject parent, final URI uri) {
		final EObject[] found = { null };
		parent.eAllContents().forEachRemaining(child -> {
			final String uriFragment = child.eResource().getURIFragment(child);
			if (uriFragment.equals(uri.fragment())) {
				found[0] = child;
			}
		});
		return found[0];
	}

	private RenameElementRefactoringHelper() {
		throw new UnsupportedOperationException();
	}
}
