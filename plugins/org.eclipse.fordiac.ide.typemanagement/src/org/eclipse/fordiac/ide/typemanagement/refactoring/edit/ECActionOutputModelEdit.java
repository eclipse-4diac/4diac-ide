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
package org.eclipse.fordiac.ide.typemanagement.refactoring.edit;

import java.util.Objects;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.typemanagement.Messages;
import org.eclipse.fordiac.ide.typemanagement.refactoring.ModelEdit;
import org.eclipse.gef.commands.Command;
import org.eclipse.ltk.core.refactoring.RefactoringStatus;

public final class ECActionOutputModelEdit extends ModelEdit<BaseECAction> {

	private final String newOutput;
	private String oldOutput;

	public ECActionOutputModelEdit(final String name, final URI elementURI, final String newOutput) {
		super(name, elementURI, BaseECAction.class);
		this.newOutput = newOutput;
	}

	@Override
	public void initializeValidationData(final BaseECAction element, final IProgressMonitor pm) {
		oldOutput = element.getOutput();
	}

	@Override
	public RefactoringStatus isValid(final BaseECAction element, final IProgressMonitor pm) {
		final RefactoringStatus status = new RefactoringStatus();
		if (!Objects.equals(oldOutput, element.getOutput())) {
			status.addFatalError(Messages.RenameElementChange_NameChanged);
		}
		return status;
	}

	@Override
	protected Command createCommand(final BaseECAction action) {
		return new Command() {
			@Override
			public void execute() {
				redo();
			}

			@Override
			public void redo() {
				action.setOutput(newOutput);
			}

			@Override
			public void undo() {
				action.setOutput(oldOutput);
			}
		};
	}
}
