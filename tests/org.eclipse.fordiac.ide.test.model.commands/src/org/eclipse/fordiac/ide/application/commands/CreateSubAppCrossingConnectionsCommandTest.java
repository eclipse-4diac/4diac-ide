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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

public class CreateSubAppCrossingConnectionsCommandTest {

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
	public void testNoCommonNetworkDirectCall() {
		final Application app1 = LibraryElementFactory.eINSTANCE.createApplication();
		app1.setName("App1"); //$NON-NLS-1$
		final FBNetwork net1 = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app1.setFBNetwork(net1);
		final FB fb1 = createFB("FB1"); //$NON-NLS-1$
		net1.getNetworkElements().add(fb1);

		final Application app2 = LibraryElementFactory.eINSTANCE.createApplication();
		app2.setName("App2"); //$NON-NLS-1$
		final FBNetwork net2 = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app2.setFBNetwork(net2);
		final FB fb2 = createFB("FB2"); //$NON-NLS-1$
		net2.getNetworkElements().add(fb2);

		assertFalse(CreateSubAppCrossingConnectionsCommand.hasCommonFBNetwork(
				fb1.getInterface().getEventOutputs().get(0),
				fb2.getInterface().getEventInputs().get(0)));

		final CreateSubAppCrossingConnectionsCommand cmd = CreateSubAppCrossingConnectionsCommand
				.createProcessBorderCrossingConnection(
						fb1.getInterface().getEventOutputs().get(0),
						fb2.getInterface().getEventInputs().get(0));

		// Expecting canExecute to be false when there is no common network
		assertFalse(cmd.canExecute());

		// And if execute is called, it should not throw ClassCastException
		cmd.execute();
	}

	@Test
	public void testCommonAncestorApplicationBetweenSubApps() {
		final Application app = LibraryElementFactory.eINSTANCE.createApplication();
		app.setName("App"); //$NON-NLS-1$
		final FBNetwork appNet = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app.setFBNetwork(appNet);

		final UntypedSubApp subApp1 = createSubApp("SubApp1"); //$NON-NLS-1$
		final UntypedSubApp subApp2 = createSubApp("SubApp2"); //$NON-NLS-1$
		appNet.getNetworkElements().add(subApp1);
		appNet.getNetworkElements().add(subApp2);

		final FB fb1 = createFB("FB1"); //$NON-NLS-1$
		final FB fb2 = createFB("FB2"); //$NON-NLS-1$
		subApp1.getSubAppNetwork().getNetworkElements().add(fb1);
		subApp2.getSubAppNetwork().getNetworkElements().add(fb2);

		final Event src = fb1.getInterface().getEventOutputs().get(0);
		final Event dst = fb2.getInterface().getEventInputs().get(0);

		assertTrue(CreateSubAppCrossingConnectionsCommand.hasCommonFBNetwork(src, dst));

		final CreateSubAppCrossingConnectionsCommand cmd = CreateSubAppCrossingConnectionsCommand
				.createProcessBorderCrossingConnection(src, dst);
		assertTrue(cmd.canExecute());

		cmd.execute();
		assertEquals(1, subApp1.getInterface().getEventOutputs().size());
		assertEquals(1, subApp2.getInterface().getEventInputs().size());
		assertEquals(1, subApp1.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, subApp2.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, appNet.getEventConnections().size());
		assertEquals(subApp1.getInterface().getEventOutputs().get(0),
				appNet.getEventConnections().get(0).getSource());
		assertEquals(subApp2.getInterface().getEventInputs().get(0),
				appNet.getEventConnections().get(0).getDestination());

		cmd.undo();
		assertTrue(subApp1.getInterface().getEventOutputs().isEmpty());
		assertTrue(subApp2.getInterface().getEventInputs().isEmpty());
		assertTrue(subApp1.getSubAppNetwork().getEventConnections().isEmpty());
		assertTrue(subApp2.getSubAppNetwork().getEventConnections().isEmpty());
		assertTrue(appNet.getEventConnections().isEmpty());

		cmd.redo();
		assertEquals(1, subApp1.getInterface().getEventOutputs().size());
		assertEquals(1, subApp2.getInterface().getEventInputs().size());
		assertEquals(1, subApp1.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, subApp2.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, appNet.getEventConnections().size());
		assertEquals(subApp1.getInterface().getEventOutputs().get(0),
				appNet.getEventConnections().get(0).getSource());
		assertEquals(subApp2.getInterface().getEventInputs().get(0),
				appNet.getEventConnections().get(0).getDestination());
	}

	@Test
	public void testCommonAncestorApplicationSubAppToFB() {
		final Application app = LibraryElementFactory.eINSTANCE.createApplication();
		app.setName("App"); //$NON-NLS-1$
		final FBNetwork appNet = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app.setFBNetwork(appNet);

		final UntypedSubApp subApp = createSubApp("SubApp1"); //$NON-NLS-1$
		appNet.getNetworkElements().add(subApp);

		final FB fb1 = createFB("FB1"); //$NON-NLS-1$
		final FB fb2 = createFB("FB2"); //$NON-NLS-1$
		subApp.getSubAppNetwork().getNetworkElements().add(fb1);
		appNet.getNetworkElements().add(fb2);

		final Event src = fb1.getInterface().getEventOutputs().get(0);
		final Event dst = fb2.getInterface().getEventInputs().get(0);

		assertTrue(CreateSubAppCrossingConnectionsCommand.hasCommonFBNetwork(src, dst));

		final CreateSubAppCrossingConnectionsCommand cmd = CreateSubAppCrossingConnectionsCommand
				.createProcessBorderCrossingConnection(src, dst);
		assertTrue(cmd.canExecute());

		cmd.execute();
		assertEquals(1, subApp.getInterface().getEventOutputs().size());
		assertEquals(1, subApp.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, appNet.getEventConnections().size());
		assertEquals(subApp.getInterface().getEventOutputs().get(0),
				appNet.getEventConnections().get(0).getSource());
		assertEquals(dst, appNet.getEventConnections().get(0).getDestination());

		cmd.undo();
		assertTrue(subApp.getInterface().getEventOutputs().isEmpty());
		assertTrue(subApp.getSubAppNetwork().getEventConnections().isEmpty());
		assertTrue(appNet.getEventConnections().isEmpty());

		cmd.redo();
		assertEquals(1, subApp.getInterface().getEventOutputs().size());
		assertEquals(1, subApp.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, appNet.getEventConnections().size());
		assertEquals(subApp.getInterface().getEventOutputs().get(0),
				appNet.getEventConnections().get(0).getSource());
		assertEquals(dst, appNet.getEventConnections().get(0).getDestination());
	}

	@Test
	public void testCommonAncestorParentSubApp() {
		final Application app = LibraryElementFactory.eINSTANCE.createApplication();
		app.setName("App"); //$NON-NLS-1$
		final FBNetwork appNet = LibraryElementFactory.eINSTANCE.createFBNetwork();
		app.setFBNetwork(appNet);

		final UntypedSubApp parentSubApp = createSubApp("ParentSubApp"); //$NON-NLS-1$
		final UntypedSubApp childSubApp = createSubApp("ChildSubApp"); //$NON-NLS-1$
		appNet.getNetworkElements().add(parentSubApp);
		parentSubApp.getSubAppNetwork().getNetworkElements().add(childSubApp);

		final FB fb1 = createFB("FB1"); //$NON-NLS-1$
		final FB fb2 = createFB("FB2"); //$NON-NLS-1$
		childSubApp.getSubAppNetwork().getNetworkElements().add(fb1);
		parentSubApp.getSubAppNetwork().getNetworkElements().add(fb2);

		final Event src = fb1.getInterface().getEventOutputs().get(0);
		final Event dst = fb2.getInterface().getEventInputs().get(0);

		assertTrue(CreateSubAppCrossingConnectionsCommand.hasCommonFBNetwork(src, dst));

		final CreateSubAppCrossingConnectionsCommand cmd = CreateSubAppCrossingConnectionsCommand
				.createProcessBorderCrossingConnection(src, dst);
		assertTrue(cmd.canExecute());

		cmd.execute();
		assertEquals(1, childSubApp.getInterface().getEventOutputs().size());
		assertTrue(parentSubApp.getInterface().getEventOutputs().isEmpty());
		assertEquals(1, childSubApp.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, parentSubApp.getSubAppNetwork().getEventConnections().size());
		assertTrue(appNet.getEventConnections().isEmpty());
		assertEquals(childSubApp.getInterface().getEventOutputs().get(0),
				parentSubApp.getSubAppNetwork().getEventConnections().get(0).getSource());
		assertEquals(dst, parentSubApp.getSubAppNetwork().getEventConnections().get(0).getDestination());

		cmd.undo();
		assertTrue(childSubApp.getInterface().getEventOutputs().isEmpty());
		assertTrue(childSubApp.getSubAppNetwork().getEventConnections().isEmpty());
		assertTrue(parentSubApp.getSubAppNetwork().getEventConnections().isEmpty());

		cmd.redo();
		assertEquals(1, childSubApp.getInterface().getEventOutputs().size());
		assertEquals(1, childSubApp.getSubAppNetwork().getEventConnections().size());
		assertEquals(1, parentSubApp.getSubAppNetwork().getEventConnections().size());
		assertTrue(appNet.getEventConnections().isEmpty());
	}
}
