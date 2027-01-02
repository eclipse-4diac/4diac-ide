/*******************************************************************************
 * Copyright (c) 2027 Pushkar Kulkarni
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Pushkar Kulkarni - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.model.helpers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.InterfaceList;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.With;
import org.eclipse.fordiac.ide.model.typelibrary.EventTypeLibrary;
import org.junit.jupiter.api.Test;

@SuppressWarnings({ "nls", "static-method" })
class InterfaceListCopierTest {

	@Test
	void copySkipsMismatchedWiths() {
		final InterfaceList source = createInterfaceListWithMismatchedWiths();

		final InterfaceList copy = source.instanceCopy();

		assertEquals(List.of("DI1"), getWithVariableNames(copy.getEventInputs().get(0).getWith()));
		assertEquals(List.of("DO1"), getWithVariableNames(copy.getEventOutputs().get(0).getWith()));
		assertSame(copy.getInputVars().get(0), copy.getEventInputs().get(0).getWith().get(0).getVariables());
		assertSame(copy.getOutputVars().get(0), copy.getEventOutputs().get(0).getWith().get(0).getVariables());
	}

	@Test
	void copySkipsWithWithoutVariable() {
		final InterfaceList source = createInterfaceListWithMismatchedWiths();
		source.getEventInputs().get(0).getWith().add(LibraryElementFactory.eINSTANCE.createWith());

		final InterfaceList copy = source.instanceCopy();

		assertEquals(List.of("DI1"), getWithVariableNames(copy.getEventInputs().get(0).getWith()));
	}

	@Test
	void copyKeepsInOutWiths() {
		final InterfaceList source = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final VarDeclaration inOutVar = createVarDeclaration("STATE", true);
		source.getInOutVars().add(inOutVar);

		final Event inputEvent = createEvent("REQ", true);
		inputEvent.getWith().add(createWith(inOutVar));
		source.getEventInputs().add(inputEvent);

		final Event outputEvent = createEvent("CNF", false);
		outputEvent.getWith().add(createWith(source.getOutMappedInOutVars().get(0)));
		source.getEventOutputs().add(outputEvent);

		final InterfaceList copy = source.instanceCopy();

		assertEquals(List.of("STATE"), getWithVariableNames(copy.getEventInputs().get(0).getWith()));
		assertEquals(List.of("STATE"), getWithVariableNames(copy.getEventOutputs().get(0).getWith()));
		assertSame(copy.getInOutVars().get(0), copy.getEventInputs().get(0).getWith().get(0).getVariables());
		assertSame(copy.getOutMappedInOutVars().get(0), copy.getEventOutputs().get(0).getWith().get(0).getVariables());
	}

	private static InterfaceList createInterfaceListWithMismatchedWiths() {
		final InterfaceList interfaceList = LibraryElementFactory.eINSTANCE.createInterfaceList();
		final VarDeclaration inputVar = createVarDeclaration("DI1", true);
		final VarDeclaration outputVar = createVarDeclaration("DO1", false);
		interfaceList.getInputVars().add(inputVar);
		interfaceList.getOutputVars().add(outputVar);

		final Event inputEvent = createEvent("REQ", true);
		inputEvent.getWith().add(createWith(inputVar));
		inputEvent.getWith().add(createWith(outputVar));
		interfaceList.getEventInputs().add(inputEvent);

		final Event outputEvent = createEvent("CNF", false);
		outputEvent.getWith().add(createWith(outputVar));
		outputEvent.getWith().add(createWith(inputVar));
		interfaceList.getEventOutputs().add(outputEvent);
		return interfaceList;
	}

	private static VarDeclaration createVarDeclaration(final String name, final boolean isInput) {
		final VarDeclaration varDecl = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		varDecl.setName(name);
		varDecl.setType(ElementaryTypes.DINT);
		varDecl.setIsInput(isInput);
		return varDecl;
	}

	private static Event createEvent(final String name, final boolean isInput) {
		final Event event = LibraryElementFactory.eINSTANCE.createEvent();
		event.setName(name);
		event.setType(EventTypeLibrary.getInstance().getType(EventTypeLibrary.EVENT));
		event.setIsInput(isInput);
		return event;
	}

	private static With createWith(final VarDeclaration variable) {
		final With with = LibraryElementFactory.eINSTANCE.createWith();
		with.setVariables(variable);
		return with;
	}

	private static List<String> getWithVariableNames(final List<With> withs) {
		return withs.stream().map(With::getVariables).map(VarDeclaration::getName).toList();
	}
}
