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
package org.eclipse.fordiac.ide.model.libraryElement.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterFB;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterType;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleECAction;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleECState;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleFBType;
import org.eclipse.fordiac.ide.model.typelibrary.impl.AdapterTypeEntryImpl;
import org.junit.jupiter.api.Test;

@SuppressWarnings({ "static-method", "nls" })
class BaseECActionAnnotationsTest {

	@Test
	void resolvesOrdinaryOutputEvents() {
		final SimpleFBType type = LibraryElementFactory.eINSTANCE.createSimpleFBType();
		type.setInterfaceList(LibraryElementFactory.eINSTANCE.createInterfaceList());
		final SimpleECState state = LibraryElementFactory.eINSTANCE.createSimpleECState();
		type.getSimpleECStates().add(state);
		final SimpleECAction action = LibraryElementFactory.eINSTANCE.createSimpleECAction();
		state.getSimpleECActions().add(action);

		final Event inputEvent = LibraryElementFactory.eINSTANCE.createEvent();
		inputEvent.setName("REQ");
		type.getInterfaceList().getEventInputs().add(inputEvent);

		final Event outputEvent = LibraryElementFactory.eINSTANCE.createEvent();
		outputEvent.setName("CNF");
		type.getInterfaceList().getEventOutputs().add(outputEvent);

		action.setOutputEvent(outputEvent);
		assertSame(outputEvent, action.getOutputEvent());

		action.setOutputEvent(null);
		assertNull(action.getOutputEvent());

		action.setOutput("req");
		assertNull(action.getOutputEvent());

		final Event output = LibraryElementFactory.eINSTANCE.createEvent();
		output.setName("REQ");
		type.getInterfaceList().getEventOutputs().add(output);

		action.setOutput("req");
		assertSame(output, action.getOutputEvent());
	}

	@Test
	void resolvesAdapterOutputEvents() {
		final SimpleFBType type = LibraryElementFactory.eINSTANCE.createSimpleFBType();
		type.setInterfaceList(LibraryElementFactory.eINSTANCE.createInterfaceList());
		final SimpleECState state = LibraryElementFactory.eINSTANCE.createSimpleECState();
		type.getSimpleECStates().add(state);
		final SimpleECAction action = LibraryElementFactory.eINSTANCE.createSimpleECAction();
		state.getSimpleECActions().add(action);
		final AdapterType adapterType = LibraryElementFactory.eINSTANCE.createAdapterType();
		adapterType.setInterfaceList(LibraryElementFactory.eINSTANCE.createInterfaceList());
		final Event input = LibraryElementFactory.eINSTANCE.createEvent();
		input.setName("RSP");
		input.setIsInput(true);
		adapterType.getInterfaceList().getEventInputs().add(input);
		final Event output = LibraryElementFactory.eINSTANCE.createEvent();
		output.setName("IND");
		output.setIsInput(false);
		adapterType.getInterfaceList().getEventOutputs().add(output);

		final Event plugEvent = addAdapter(type, "plug", false, adapterType);
		final Event socketEvent = addAdapter(type, "socket", true, adapterType);

		action.setOutputEvent(plugEvent);
		assertEquals("plug.IND", action.getOutput());
		assertSame(plugEvent, action.getOutputEvent());

		action.setOutput("SOCKET.rsp");
		assertSame(socketEvent, action.getOutputEvent());

		action.setOutput("missing.RSP");
		assertNull(action.getOutputEvent());

		action.setOutput("plug.missing");
		assertNull(action.getOutputEvent());

		action.setOutput("plug.rsp");
		assertNull(action.getOutputEvent());

		action.setOutput("socket.ind");
		assertNull(action.getOutputEvent());
	}

	@Test
	void detachedActionHasNoOutputEvent() {
		final SimpleECAction action = LibraryElementFactory.eINSTANCE.createSimpleECAction();
		action.setOutput("plug.EVT");
		assertNull(action.getOutputEvent());
	}

	private static Event addAdapter(final SimpleFBType type, final String name, final boolean socket,
			final AdapterType adapterType) {
		final AdapterDeclaration declaration = LibraryElementFactory.eINSTANCE.createAdapterDeclaration();
		declaration.setName(name);
		final AdapterFB adapter = LibraryElementFactory.eINSTANCE.createAdapterFB();
		adapter.setName(name);
		adapter.setInterface(EcoreUtil.copy((socket ? adapterType : createPlugType(adapterType)).getInterfaceList()));
		declaration.setAdapterFB(adapter);

		if (socket) {
			type.getInterfaceList().getSockets().add(declaration);
		} else {
			type.getInterfaceList().getPlugs().add(declaration);
		}
		return adapter.getInterface().getEventInputs().getFirst();
	}

	@SuppressWarnings("restriction")
	protected static AdapterType createPlugType(final AdapterType adapterType) {
		return AdapterTypeEntryImpl.createPlugType(adapterType);
	}
}
