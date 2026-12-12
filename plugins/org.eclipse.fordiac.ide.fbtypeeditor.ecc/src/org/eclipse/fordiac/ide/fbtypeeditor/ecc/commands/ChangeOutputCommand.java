/*******************************************************************************
 * Copyright (c) 2008, 2009, 2015 Profactor GmbH, fortiss GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Gerhard Ebenhofer, Monika Wenger
 *     - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.fbtypeeditor.ecc.commands;

import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.gef.commands.Command;

/**
 * The Class ChangeOutputCommand.
 */
public class ChangeOutputCommand extends Command {

	/** The ec action. */
	private final BaseECAction ecAction;

	/** The event. */
	private final Event event;

	/** The old event. */
	private String oldEventName;

	/**
	 * Instantiates a new change output command.
	 *
	 * @param action      the action
	 * @param outputEvent the output event
	 */
	public ChangeOutputCommand(final BaseECAction action, final Event outputEvent) {
		this.ecAction = action;
		this.event = outputEvent;
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see org.eclipse.gef.commands.Command#execute()
	 */
	@Override
	public void execute() {
		oldEventName = ecAction.getOutputName();
		redo();
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see org.eclipse.gef.commands.Command#undo()
	 */
	@Override
	public void undo() {
		ecAction.setOutputName(oldEventName);
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see org.eclipse.gef.commands.Command#redo()
	 */
	@Override
	public void redo() {
		ecAction.setOutput(event);
	}
}
