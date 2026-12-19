/*******************************************************************************
 * Copyright (c) 2020, 2025 Johannes Kepler University
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Alois Zoitl - initial API and implementation and/or initial documentation
 *   Pushkar Kulkarni - added handler enablement check
 *******************************************************************************/
package org.eclipse.fordiac.ide.application.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.runtime.Status;
import org.eclipse.fordiac.ide.application.editparts.AbstractBlockFBNElementEditPart;
import org.eclipse.fordiac.ide.model.helpers.FBNetworkElementHelper;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterFB;
import org.eclipse.fordiac.ide.model.libraryElement.BlockFBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.FB;
import org.eclipse.fordiac.ide.model.libraryElement.SubApp;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.ui.ISources;
import org.eclipse.ui.handlers.HandlerUtil;

public class ChangeType extends AbstractHandler {

	@Override
	public Object execute(final ExecutionEvent event) throws ExecutionException {
		final AbstractBlockFBNElementEditPart element = getSelectedFBElementEditPart(
				HandlerUtil.getCurrentSelection(event));
		if (null != element && isChangeTypeSupported(element.getModel())) {
			element.performDirectEdit();
			return Status.OK_STATUS;
		}
		return Status.CANCEL_STATUS;
	}

	@Override
	public void setEnabled(final Object evaluationContext) {
		final Object selection = HandlerUtil.getVariable(evaluationContext,
				ISources.ACTIVE_CURRENT_SELECTION_NAME);
		final AbstractBlockFBNElementEditPart element = (selection instanceof final ISelection isel)
				? getSelectedFBElementEditPart(isel)
				: null;
		setBaseEnabled((element != null) && isChangeTypeSupported(element.getModel()));
	}

	private static boolean isChangeTypeSupported(final BlockFBNetworkElement model) {
		return !FBNetworkElementHelper.isContainedInTypedInstance(model)
				&& !(model instanceof final FB fb && fb.isResourceTypeFB())
				&& !(model instanceof AdapterFB)
				&& !(model instanceof final SubApp subApp && subApp.isUnfolded());
	}

	private static AbstractBlockFBNElementEditPart getSelectedFBElementEditPart(final ISelection selection) {
		if (selection instanceof final StructuredSelection structSel
				&& structSel.size() == 1
				&& structSel.getFirstElement() instanceof final AbstractBlockFBNElementEditPart fbnElEP) {
			return fbnElEP;
		}
		return null;
	}
}
