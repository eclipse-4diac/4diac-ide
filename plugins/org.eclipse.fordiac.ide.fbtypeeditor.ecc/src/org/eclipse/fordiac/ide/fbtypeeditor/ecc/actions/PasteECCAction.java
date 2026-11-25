/*******************************************************************************
 * Copyright (c) 2026 Vikash Kumar Sinha
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Vikash Kumar Sinha
 *     - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.fbtypeeditor.ecc.actions;

import org.eclipse.draw2d.FigureCanvas;
import org.eclipse.draw2d.geometry.Point;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.Messages;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.commands.PasteECCCommand;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.editparts.ECCEditPart;
import org.eclipse.fordiac.ide.model.CoordinateConverter;
import org.eclipse.fordiac.ide.model.libraryElement.ECC;
import org.eclipse.fordiac.ide.model.libraryElement.Position;
import org.eclipse.fordiac.ide.ui.FordiacClipboard;
import org.eclipse.gef.GraphicalViewer;
import org.eclipse.gef.ui.actions.SelectionAction;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.actions.ActionFactory;

public class PasteECCAction extends SelectionAction {

	private Point menuPos;

	public PasteECCAction(final IWorkbenchPart part) {
		super(part);
		setId(ActionFactory.PASTE.getId());
		setText(Messages.ECCActions_Paste);
		final ISharedImages sharedImages = PlatformUI.getWorkbench().getSharedImages();
		setImageDescriptor(sharedImages.getImageDescriptor(ISharedImages.IMG_TOOL_PASTE));
		setDisabledImageDescriptor(sharedImages.getImageDescriptor(ISharedImages.IMG_TOOL_PASTE_DISABLED));
	}

	public void setViewerControl(final FigureCanvas canvas) {
		if (canvas != null) {
			canvas.addMenuDetectListener(e -> menuPos = new Point(canvas.toControl(e.x, e.y)));
		}
	}

	@Override
	protected boolean calculateEnabled() {
		final ECC ecc = getECC();
		final ECCCopyPasteData data = getClipboardData();
		return (ecc != null) && !data.isEmpty() && (data.sourceType() == ecc.getBasicFBType());
	}

	@Override
	public void runWithEvent(final Event event) {
		if ((event != null) && (event.widget instanceof FigureCanvas)) {
			menuPos = null;
		}
		super.runWithEvent(event);
	}

	@Override
	public void run() {
		execute(new PasteECCCommand(getClipboardData(), getECC(), calculatePastePos()));
		menuPos = null;
	}

	private static ECCCopyPasteData getClipboardData() {
		final Object content = FordiacClipboard.INSTANCE.getGraphicalContents();
		return (content instanceof final ECCCopyPasteData data) ? data : ECCCopyPasteData.EMPTY;
	}

	private ECC getECC() {
		return getWorkbenchPart().getAdapter(ECC.class);
	}

	private Position calculatePastePos() {
		final GraphicalViewer viewer = getWorkbenchPart().getAdapter(GraphicalViewer.class);
		final FigureCanvas canvas = (FigureCanvas) viewer.getControl();
		final Rectangle area = canvas.getClientArea();

		final Point pos = (menuPos != null) ? menuPos.getCopy()
				: new Point(canvas.toControl(Display.getCurrent().getCursorLocation()));
		if (!area.contains(pos.x, pos.y)) {
			pos.setLocation(area.width / 2, area.height / 2);
		}

		if (viewer.getEditPartForModel(getECC()) instanceof final ECCEditPart eccEditPart) {
			eccEditPart.getFigure().translateToRelative(pos);
		}
		return CoordinateConverter.INSTANCE.createPosFromScreenCoordinates(pos.x, pos.y);
	}
}
