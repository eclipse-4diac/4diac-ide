/*******************************************************************************
 * Copyright (c) 2025 Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Jobst - initial API and implementation and/or initial documentation
 *   Kaavya Manimathavan - move sync to checkConditions (#2484)
 *******************************************************************************/
package org.eclipse.fordiac.ide.structuredtextcore.ui.refactoring;

import java.lang.reflect.InvocationTargetException;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.ltk.core.refactoring.RefactoringStatus;
import org.eclipse.ltk.core.refactoring.participants.CheckConditionsContext;
import org.eclipse.xtext.ui.refactoring.ui.SyncUtil;
import org.eclipse.xtext.ui.refactoring2.participant.XtextRenameResourceParticipant;

import com.google.inject.Inject;

@SuppressWarnings("restriction")
public class STCoreRenameResourceParticipant extends XtextRenameResourceParticipant {

	@Inject
	private SyncUtil syncUtil;

	@Override
	public RefactoringStatus checkConditions(final IProgressMonitor pm, final CheckConditionsContext context)
			throws OperationCanceledException {
		try {
			syncUtil.totalSync(true, true, false);
		} catch (final InvocationTargetException e) {
			final RefactoringStatus status = new RefactoringStatus();
			final Throwable cause = e.getCause();
			status.addFatalError(cause != null ? cause.getMessage() : e.getMessage());
			return status;
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new OperationCanceledException();
		}
		return super.checkConditions(pm, context);
	}
}
