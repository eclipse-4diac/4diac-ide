/*******************************************************************************
 * Copyright (c) 2026 Arnav Yadav
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Arnav Yadav - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.model.commands.change;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.junit.jupiter.api.Test;

@SuppressWarnings("nls")
class TransferCommentsOfConnectedPinsCommandTest {

	@Test
	void testExecuteUndoRedo() {
		final IInterfaceElement source = createPin("Motor Run");
		final IInterfaceElement target1 = createPin("Old Comment 1");
		final IInterfaceElement target2 = createPin("Old Comment 2");

		final var command = new TransferCommentsOfConnectedPinsCommand(Map.of(source, List.of(target1, target2)));
		assertTrue(command.canExecute());

		command.execute();
		assertComments("Motor Run", "Motor Run", target1, target2);

		assertTrue(command.canUndo());
		command.undo();
		assertComments("Old Comment 1", "Old Comment 2", target1, target2);

		assertTrue(command.canRedo());
		command.redo();
		assertComments("Motor Run", "Motor Run", target1, target2);

		assertEquals("Motor Run", source.getComment());
	}

	@Test
	void testUndoWithSharedTarget() {
		final IInterfaceElement source1 = createPin("Source 1");
		final IInterfaceElement source2 = createPin("Source 2");
		final IInterfaceElement target = createPin("Old Comment");

		final var command = new TransferCommentsOfConnectedPinsCommand(
				Map.of(source1, List.of(target), source2, List.of(target)));
		command.execute();
		command.undo();

		assertEquals("Old Comment", target.getComment());
	}

	@Test
	void testNotExecutableWithoutTargets() {
		assertFalse(new TransferCommentsOfConnectedPinsCommand(Map.of()).canExecute());
		assertFalse(new TransferCommentsOfConnectedPinsCommand(Map.of(createPin("Motor Run"), List.of())).canExecute());
	}

	private static void assertComments(final String expected1, final String expected2, final IInterfaceElement target1,
			final IInterfaceElement target2) {
		assertEquals(expected1, target1.getComment());
		assertEquals(expected2, target2.getComment());
	}

	private static IInterfaceElement createPin(final String comment) {
		final IInterfaceElement pin = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		pin.setComment(comment);
		return pin;
	}
}
