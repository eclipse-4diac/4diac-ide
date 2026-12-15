/*******************************************************************************
 * Copyright (c) 2021 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Alois Zoitl - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.gef.figures;

import org.eclipse.draw2d.FreeformFigure;
import org.eclipse.draw2d.geometry.Rectangle;
import org.eclipse.fordiac.ide.gef.editparts.ZoomScalableFreeformRootEditPart;
import org.eclipse.fordiac.ide.gef.utilities.ModuloExtentCalculator;
import org.eclipse.gef.LayerConstants;

public class ModuloFreeformFigure extends AbstractFreeformFigure {
	private final ZoomScalableFreeformRootEditPart zoomScalableFreeformRootEditPart;
	private final boolean useFeedbackLayer;

	public static final int BASE_HEIGHT = 200;

	public ModuloFreeformFigure(final ZoomScalableFreeformRootEditPart zoomScalableFreeformRootEditPart) {
		this(zoomScalableFreeformRootEditPart, true);
	}

	public ModuloFreeformFigure(final ZoomScalableFreeformRootEditPart zoomScalableFreeformRootEditPart,
			final boolean useFeedbackLayer) {
		this.zoomScalableFreeformRootEditPart = zoomScalableFreeformRootEditPart;
		this.useFeedbackLayer = useFeedbackLayer;
	}

	@Override
	protected Rectangle calculateFreeformExtent() {
		// adjust size to be a multiple of the base width/height
		Rectangle contentsExtent = getUnscaledContentsExtent();
		contentsExtent.shrink(getInsets()); // take any border into our calculation
		contentsExtent = ModuloExtentCalculator.calculateModuloExtent(contentsExtent);
		contentsExtent.scale(getZoomScalableFreeformRootEditPart().getZoomManager().getZoom());
		return contentsExtent;
	}

	protected Rectangle getUnscaledContentsExtent() {
		final Rectangle contentsExtent = ((FreeformFigure) getZoomScalableFreeformRootEditPart().getContentPane())
				.getFreeformExtent().getCopy();
		if (useFeedbackLayer) {
			// add handle and feedback layer so that dragging elements result in growing the
			// modulo extend
			contentsExtent.union(
					((FreeformFigure) getZoomScalableFreeformRootEditPart().getLayer(LayerConstants.HANDLE_LAYER))
							.getFreeformExtent());
			contentsExtent.union(
					((FreeformFigure) getZoomScalableFreeformRootEditPart().getLayer(LayerConstants.FEEDBACK_LAYER))
							.getFreeformExtent());
		}
		return contentsExtent;
	}

	protected final ZoomScalableFreeformRootEditPart getZoomScalableFreeformRootEditPart() {
		return zoomScalableFreeformRootEditPart;
	}

}
