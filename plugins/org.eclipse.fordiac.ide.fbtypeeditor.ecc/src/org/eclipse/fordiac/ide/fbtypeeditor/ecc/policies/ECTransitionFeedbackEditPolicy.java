/*******************************************************************************
 * Copyright (c) 2020 Johannes Kepler University Linz
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Alois Zoitl - spline based selection feedback to be better harmonized with
 *                 other selections
 *******************************************************************************/
package org.eclipse.fordiac.ide.fbtypeeditor.ecc.policies;

import java.util.Optional;

import org.eclipse.draw2d.ConnectionLocator;
import org.eclipse.draw2d.IFigure;
import org.eclipse.draw2d.PolylineConnection;
import org.eclipse.draw2d.geometry.Point;
import org.eclipse.draw2d.geometry.PointList;
import org.eclipse.draw2d.geometry.PrecisionPoint;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.figures.ECCTransitionRouter;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.figures.SplineConnection;
import org.eclipse.fordiac.ide.gef.handles.ScrollingConnectionEndpointHandle;
import org.eclipse.fordiac.ide.gef.policies.FeedbackConnectionEndpointEditPolicy;
import org.eclipse.fordiac.ide.gef.policies.ModifiedMoveHandle;
import org.eclipse.gef.ConnectionEditPart;
import org.eclipse.gef.handles.ConnectionEndpointHandle;

public class ECTransitionFeedbackEditPolicy extends FeedbackConnectionEndpointEditPolicy {
	@Override
	protected IFigure createSelectionFeedbackFigure(final PolylineConnection connFigure) {
		final SplineConnection figure = new SplineConnection();
		figure.setLineWidth(connFigure.getLineWidth() + 5);
		figure.setAlpha(ModifiedMoveHandle.SELECTION_FILL_ALPHA);
		figure.setForegroundColor(ModifiedMoveHandle.getSelectionColor());
		figure.setPoints(connFigure.getPoints().getCopy());
		return figure;
	}

	@Override
	protected ConnectionEndpointHandle createConnectionEndPointHandle(final ConnectionEditPart connectionEditPart,
			final int connectionLocator) {
		return new ECTransitionEndpointHandle(connectionEditPart, connectionLocator);
	}

	private class ECTransitionEndpointHandle extends ScrollingConnectionEndpointHandle {

		public ECTransitionEndpointHandle(final ConnectionEditPart owner, final int endPoint) {
			super(owner, endPoint);
			setLocator(new ConnectionLocator(getConnection(), endPoint) {
				@Override
				protected Point getLocation(final PointList points) {
					final Optional<Point> bp = ECCTransitionRouter.getBendpointLocation(getConnection());
					if (bp.isEmpty()) {
						return super.getLocation(points);
					}
					final PrecisionPoint bendpos = new PrecisionPoint(bp.get());
					getConnection().translateToAbsolute(bendpos);

					return switch (getAlignment()) {
					case SOURCE -> {
						final var p = new PrecisionPoint(getConnection().getSourceAnchor().getLocation(bendpos));
						getConnection().translateToRelative(p);
						yield p;
					}
					case TARGET -> {
						final var p = new PrecisionPoint(getConnection().getTargetAnchor().getLocation(bendpos));
						getConnection().translateToRelative(p);
						yield p;
					}
					default -> super.getLocation(points);
					};
				}
			});
		}
	}
}
