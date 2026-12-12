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
package org.eclipse.fordiac.ide.typemanagement.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterType;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.model.libraryElement.BasicFBType;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleFBType;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.systemmanagement.SystemManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@SuppressWarnings("nls")
class ECActionOutputRenameTest {
	private IProject project;
	private TypeLibrary typeLibrary;

	@BeforeAll
	static void preloadSystemManager() {
		SystemManager.INSTANCE.name();
	}

	@BeforeEach
	void loadFixture() throws Exception {
		RefactoringTestSupport.flushUndoHistory();
		project = RefactoringTestSupport.importProjectIntoWorkspace("ECConditionRenameTest",
				"data/ECConditionRenameTest");
		typeLibrary = TypeLibraryManager.INSTANCE.getTypeLibrary(project);
		project.build(IncrementalProjectBuilder.FULL_BUILD, new NullProgressMonitor());
	}

	@AfterEach
	void disposeFixture() throws Exception {
		RefactoringTestSupport.deleteProject(project);
	}

	@Test
	void renameOutputEventUpdatesMatchingActionsAndSupportsUndoRedo() throws Exception {
		assertOutputs("EO", "eo", "OTHER", "adp.REQ", "otherAdp.REQ", "Missing");
		RefactoringTestSupport.performElementRename(
				EcoreUtil.getURI(getFBType().getInterfaceList().getEventOutputs().get(0)), "DONE");
		assertOutputs("DONE", "DONE", "OTHER", "adp.REQ", "otherAdp.REQ", "Missing");
		RefactoringTestSupport.undoLastRefactoring();
		assertOutputs("EO", "eo", "OTHER", "adp.REQ", "otherAdp.REQ", "Missing");
		RefactoringTestSupport.redoLastRefactoring();
		assertOutputs("DONE", "DONE", "OTHER", "adp.REQ", "otherAdp.REQ", "Missing");
	}

	@Test
	void renameAdapterTypeEventUpdatesQualifiedActions() throws Exception {
		final var entry = typeLibrary.getTypeEntry(project.getFile("Type Library/ActionAdapter.adp"));
		final var adapter = assertInstanceOf(AdapterType.class, entry.getType());
		RefactoringTestSupport
				.performElementRename(EcoreUtil.getURI(adapter.getInterfaceList().getEventInputs().get(0)), "NEWREQ");
		assertOutputs("EO", "eo", "OTHER", "adp.NEWREQ", "otherAdp.NEWREQ", "Missing");
		RefactoringTestSupport.undoLastRefactoring();
		assertOutputs("EO", "eo", "OTHER", "adp.REQ", "otherAdp.REQ", "Missing");
	}

	@Test
	void renameAdapterUpdatesQualifiedActionsAndSupportsUndoRedo() throws Exception {
		RefactoringTestSupport.performElementRename(
				EcoreUtil.getURI(getFBType().getInterfaceList().getSockets().get(0)), "renamedAdp");
		assertOutputs("EO", "eo", "OTHER", "renamedAdp.REQ", "otherAdp.REQ", "Missing");
		RefactoringTestSupport.undoLastRefactoring();
		assertOutputs("EO", "eo", "OTHER", "adp.REQ", "otherAdp.REQ", "Missing");
		RefactoringTestSupport.redoLastRefactoring();
		assertOutputs("EO", "eo", "OTHER", "renamedAdp.REQ", "otherAdp.REQ", "Missing");
	}

	@Test
	void renameSimpleOutputEventUpdatesOnlyMatchingOutputs() throws Exception {
		RefactoringTestSupport.performElementRename(
				EcoreUtil.getURI(getSimpleFBType().getInterfaceList().getEventOutputs().get(0)), "DONE");
		assertSimpleOutputs("DONE", "DONE", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
		RefactoringTestSupport.undoLastRefactoring();
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
	}

	@Test
	void renameSimpleInputEventDoesNotUpdateActionOutput() throws Exception {
		RefactoringTestSupport.performElementRename(
				EcoreUtil.getURI(getSimpleFBType().getInterfaceList().getEventInputs().get(0)), "NEWINPUT");
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
	}

	@Test
	void renameSimpleSocketUpdatesQualifiedActionsAndSupportsUndoRedo() throws Exception {
		RefactoringTestSupport.performElementRename(
				EcoreUtil.getURI(getSimpleFBType().getInterfaceList().getSockets().get(0)), "renamedSocket");
		assertSimpleOutputs("EO", "eo", "EI", "renamedSocket.REQ", "plug.REQ", "renamedSocket.CNF", "plug.CNF",
				"other.REQ");
		RefactoringTestSupport.undoLastRefactoring();
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
		RefactoringTestSupport.redoLastRefactoring();
		assertSimpleOutputs("EO", "eo", "EI", "renamedSocket.REQ", "plug.REQ", "renamedSocket.CNF", "plug.CNF",
				"other.REQ");
	}

	@Test
	void renameSimplePlugUpdatesQualifiedActionsAndSupportsUndoRedo() throws Exception {
		RefactoringTestSupport.performElementRename(
				EcoreUtil.getURI(getSimpleFBType().getInterfaceList().getPlugs().get(0)), "renamedPlug");
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "renamedPlug.REQ", "socket.CNF", "renamedPlug.CNF",
				"other.REQ");
		RefactoringTestSupport.undoLastRefactoring();
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
		RefactoringTestSupport.redoLastRefactoring();
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "renamedPlug.REQ", "socket.CNF", "renamedPlug.CNF",
				"other.REQ");
	}

	@Test
	void renameAdapterInputEventMatchesSocketButNotPlugOrOtherType() throws Exception {
		final var adapter = assertInstanceOf(AdapterType.class,
				typeLibrary.getTypeEntry(project.getFile("Type Library/ActionAdapter.adp")).getType());
		RefactoringTestSupport
				.performElementRename(EcoreUtil.getURI(adapter.getInterfaceList().getEventInputs().get(0)), "NEWREQ");
		assertSimpleOutputs("EO", "eo", "EI", "socket.NEWREQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
		RefactoringTestSupport.undoLastRefactoring();
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.CNF", "other.REQ");
	}

	@Test
	void renameAdapterOutputEventMatchesPlugButNotSocket() throws Exception {
		final var adapter = assertInstanceOf(AdapterType.class,
				typeLibrary.getTypeEntry(project.getFile("Type Library/ActionAdapter.adp")).getType());
		RefactoringTestSupport
				.performElementRename(EcoreUtil.getURI(adapter.getInterfaceList().getEventOutputs().get(0)), "NEWCNF");
		assertSimpleOutputs("EO", "eo", "EI", "socket.REQ", "plug.REQ", "socket.CNF", "plug.NEWCNF", "other.REQ");
	}

	private void assertSimpleOutputs(final String... expected) {
		final var actions = new ArrayList<String>();
		getSimpleFBType().eAllContents().forEachRemaining(element -> {
			if (element instanceof final BaseECAction action) {
				actions.add(action.getOutputName());
			}
		});
		assertEquals(List.of(expected), actions);
	}

	private SimpleFBType getSimpleFBType() {
		final var entry = typeLibrary.getTypeEntry(project.getFile("Type Library/SimpleActionRename.fbt"));
		assertNotNull(entry);
		return assertInstanceOf(SimpleFBType.class, entry.getType());
	}

	private void assertOutputs(final String... expected) {
		final var actions = getFBType().getECC().getECState().get(1).getECAction();
		assertEquals(expected.length, actions.size());
		for (int i = 0; i < expected.length; i++) {
			assertEquals(expected[i], actions.get(i).getOutputName());
		}
	}

	private BasicFBType getFBType() {
		final var entry = typeLibrary.getTypeEntry(project.getFile("Type Library/ConditionRename.fbt"));
		assertNotNull(entry);
		return assertInstanceOf(BasicFBType.class, entry.getType());
	}
}
