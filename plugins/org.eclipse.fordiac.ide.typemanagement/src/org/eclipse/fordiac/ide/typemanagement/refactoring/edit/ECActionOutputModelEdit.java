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

	private final String newOutputName;
	private String oldOutputName;

	public ECActionOutputModelEdit(final String name, final URI elementURI, final String newOutputName) {
		super(name, elementURI, BaseECAction.class);
		this.newOutputName = newOutputName;
	}

	@Override
	public void initializeValidationData(final BaseECAction element, final IProgressMonitor pm) {
		oldOutputName = element.getOutputName();
	}

	@Override
	public RefactoringStatus isValid(final BaseECAction element, final IProgressMonitor pm) {
		final RefactoringStatus status = new RefactoringStatus();
		if (!Objects.equals(oldOutputName, element.getOutputName())) {
			status.addFatalError(Messages.RenameElementChange_NameChanged);
		}
		return status;
	}

	@Override
	protected Command createCommand(final BaseECAction action) {
		return new Command() {
			@Override
			public void execute() {
				action.setOutputName(newOutputName);
			}

			@Override
			public void redo() {
				action.setOutputName(newOutputName);
			}

			@Override
			public void undo() {
				action.setOutputName(oldOutputName);
			}
		};
	}
}
