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
package org.eclipse.fordiac.ide.model.search.types;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterFB;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterType;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.model.libraryElement.BaseFBType;
import org.eclipse.fordiac.ide.model.libraryElement.BasicFBType;
import org.eclipse.fordiac.ide.model.libraryElement.ECState;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleECState;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleFBType;
import org.eclipse.fordiac.ide.model.search.LiveSearchContext;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;

/**
 * Finds EC actions whose output references an adapter event.
 */
public final class ECActionOutputInstanceSearch extends IEC61499ElementSearch {

	/**
	 * Searches all types in the project for an EC action that references the
	 * provided adapter event.
	 *
	 * @param event an adapter type event
	 */
	public ECActionOutputInstanceSearch(final Event event) {
		super(new LiveSearchContext(TypeLibraryManager.INSTANCE.getTypeLibraryFromContext(event)),
				createSearchFilter(event), new ActionChildrenProvider());
	}

	@Override
	public List<BaseECAction> performSearch() {
		return super.performSearch().stream().map(BaseECAction.class::cast).toList();
	}

	private static IEC61499SearchFilter createSearchFilter(final Event event) {
		if (!(event.getFBType() instanceof AdapterType)) {
			throw new IllegalArgumentException("The event must belong to an adapter type"); //$NON-NLS-1$
		}
		return searchCandidate -> searchCandidate instanceof final BaseECAction action && matches(action, event);
	}

	private static boolean matches(final BaseECAction action, final Event event) {
		final Event actionEvent = action.getOutputEvent();
		return actionEvent != null && actionEvent.getBlockFBNetworkElement() instanceof final AdapterFB adapterFB
				&& adapterFB.getTypeEntry() == event.getFBType().getTypeEntry() // same adapter type
				&& Objects.equals(actionEvent.getName(), event.getName()); // same event name
	}

	private static final class ActionChildrenProvider implements ISearchChildrenProvider {
		@Override
		public boolean hasChildren(final EObject obj) {
			return obj instanceof BaseFBType;
		}

		@Override
		public Stream<? extends EObject> getChildren(final EObject obj) {
			return switch (obj) {
			case final BasicFBType basicFBType when basicFBType.getECC() != null ->
				basicFBType.getECC().getECState().stream().map(ECState::getECActions).flatMap(List::stream);
			case final SimpleFBType simpleFBType ->
				simpleFBType.getSimpleECStates().stream().map(SimpleECState::getECActions).flatMap(List::stream);
			case null, default -> Stream.empty();
			};
		}
	}
}
