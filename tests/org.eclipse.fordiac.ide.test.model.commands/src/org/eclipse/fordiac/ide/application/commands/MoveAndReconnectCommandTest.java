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
 *   Tisya Gupta - initial API and implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.application.commands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.draw2d.geometry.Point;
import org.eclipse.fordiac.ide.model.libraryElement.Application;
import org.eclipse.fordiac.ide.model.libraryElement.BasicFBType;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.FB;
import org.eclipse.fordiac.ide.model.libraryElement.FBNetwork;
import org.eclipse.fordiac.ide.model.libraryElement.InterfaceList;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.UntypedSubApp;
import org.eclipse.fordiac.ide.test.model.typelibrary.FBTypeEntryMock;
import org.junit.jupiter.api.Test;

public class MoveAndReconnectCommandTest {

	private static FB createFB(final String name) {
		final FB fb = LibraryElementFactory.eINSTANCE.createFB();
		fb.setName(name);
		fb.setPosition(LibraryElementFactory.eINSTANCE.createPosition());
		final InterfaceList il = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final Event ei = LibraryElementFactory.eINSTANCE.createEvent();
		ei.setName("EI"); //$NON-NLS-1$
		ei.setIsInput(true);
		ei.setType(org.eclipse.fordiac.ide.model.typelibrary.EventTypeLibrary.getInstance().getType(null));
		il.getEventInputs().add(ei);

		final Event eo = LibraryElementFactory.eINSTANCE.createEvent();
		eo.setName("EO"); //$NON-NLS-1$
		eo.setIsInput(false);
		eo.setType(org.eclipse.fordiac.ide.model.typelibrary.EventTypeLibrary.getInstance().getType(null));
		il.getEventOutputs().add(eo);

		fb.setInterface(il);
		final BasicFBType type = LibraryElementFactory.eINSTANCE.createBasicFBType();
		type.setName("Type_" + name); //$NON-NLS-1$
		fb.setTypeEntry(new FBTypeEntryMock(type, null, null));
		return fb;
	}

	private static UntypedSubApp createSubApp(final String name) {
		final UntypedSubApp subApp = LibraryElementFactory.eINSTANCE.createUntypedSubApp();
		subApp.setName(name);
		subApp.setPosition(LibraryElementFactory.eINSTANCE.createPosition());
		subApp.setInterface(LibraryElementFactory.eINSTANCE.createInterfaceList());
		subApp.setSubAppNetwork(LibraryElementFactory.eINSTANCE.createFBNetwork());
		return subApp;
	}

	@Test
	public void testMoveConnectedFBToDifferentApplication() {
		final Application app1 = LibraryElementFactory.eINSTANCE.createApplication();
		app1.setName("App1"); //$NON-NLS-1$
		final FBNetwork app1Net = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app1.setFBNetwork(app1Net);

		final UntypedSubApp subApp = createSubApp("SubApp1"); //$NON-NLS-1$
		app1Net.getNetworkElements().add(subApp);

		final FB fbIn = createFB("FBIn"); //$NON-NLS-1$
		final FB fbMid = createFB("FBMid"); //$NON-NLS-1$
		final FB fbOut = createFB("FBOut"); //$NON-NLS-1$
		app1Net.getNetworkElements().add(fbIn);
		subApp.getSubAppNetwork().getNetworkElements().add(fbMid);
		app1Net.getNetworkElements().add(fbOut);

		CreateSubAppCrossingConnectionsCommand.createProcessBorderCrossingConnection(
				fbIn.getInterface().getEventOutputs().get(0),
				fbMid.getInterface().getEventInputs().get(0)).execute();
		CreateSubAppCrossingConnectionsCommand.createProcessBorderCrossingConnection(
				fbMid.getInterface().getEventOutputs().get(0),
				fbOut.getInterface().getEventInputs().get(0)).execute();

		assertEquals(1, subApp.getInterface().getEventInputs().size());
		assertEquals(1, subApp.getInterface().getEventOutputs().size());
		assertEquals(2, subApp.getSubAppNetwork().getEventConnections().size());
		assertEquals(2, app1Net.getEventConnections().size());

		final Application app2 = LibraryElementFactory.eINSTANCE.createApplication();
		app2.setName("App2"); //$NON-NLS-1$
		final FBNetwork app2Net = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app2.setFBNetwork(app2Net);

		final MoveAndReconnectCommand cmd = new MoveAndReconnectCommand(List.of(fbMid), new Point(0, 0), app2Net);
		assertTrue(cmd.canExecute());

		cmd.execute();
		assertEquals(app2Net, fbMid.getFbNetwork());
		assertTrue(subApp.getInterface().getEventInputs().isEmpty());
		assertTrue(subApp.getInterface().getEventOutputs().isEmpty());
		assertTrue(subApp.getSubAppNetwork().getEventConnections().isEmpty());
		assertTrue(app1Net.getEventConnections().isEmpty());
		assertTrue(app2Net.getEventConnections().isEmpty());
		assertTrue(fbIn.getInterface().getEventOutputs().get(0).getOutputConnections().isEmpty());
		assertTrue(fbMid.getInterface().getEventInputs().get(0).getInputConnections().isEmpty());
		assertTrue(fbMid.getInterface().getEventOutputs().get(0).getOutputConnections().isEmpty());
		assertTrue(fbOut.getInterface().getEventInputs().get(0).getInputConnections().isEmpty());

		cmd.undo();
		assertEquals(subApp.getSubAppNetwork(), fbMid.getFbNetwork());
		assertEquals(1, subApp.getInterface().getEventInputs().size());
		assertEquals(1, subApp.getInterface().getEventOutputs().size());
		assertEquals(2, subApp.getSubAppNetwork().getEventConnections().size());
		assertEquals(2, app1Net.getEventConnections().size());
		assertTrue(app2Net.getEventConnections().isEmpty());
		assertEquals(1, fbIn.getInterface().getEventOutputs().get(0).getOutputConnections().size());
		assertEquals(1, fbMid.getInterface().getEventInputs().get(0).getInputConnections().size());
		assertEquals(1, fbMid.getInterface().getEventOutputs().get(0).getOutputConnections().size());
		assertEquals(1, fbOut.getInterface().getEventInputs().get(0).getInputConnections().size());

		cmd.redo();
		assertEquals(app2Net, fbMid.getFbNetwork());
		assertTrue(subApp.getInterface().getEventInputs().isEmpty());
		assertTrue(subApp.getInterface().getEventOutputs().isEmpty());
		assertTrue(subApp.getSubAppNetwork().getEventConnections().isEmpty());
		assertTrue(app1Net.getEventConnections().isEmpty());
		assertTrue(app2Net.getEventConnections().isEmpty());
	}
}
