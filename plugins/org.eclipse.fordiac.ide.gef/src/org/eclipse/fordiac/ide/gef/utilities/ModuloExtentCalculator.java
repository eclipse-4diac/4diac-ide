/*******************************************************************************
 * Copyright (c) 2021 Primetals Technologies Austria GmbH, Pushkar Kulkarni
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Pushkar Kulkarni - extracted from ModuloFreeformFigure
 *******************************************************************************/
package org.eclipse.fordiac.ide.gef.utilities;

import org.eclipse.draw2d.geometry.Rectangle;

/**
 * Shared helper for snapping drawing-area bounds to multiples of a base unit.
 *
 * <p>
 * The working area grows in fixed steps so that the drawing canvas keeps a
 * stable grid-aligned size.
 */
public final class ModuloExtentCalculator {

	public static final int DEFAULT_BASE_WIDTH = 400;
	public static final int DEFAULT_BASE_HEIGHT = 200;

	private ModuloExtentCalculator() {
		throw new UnsupportedOperationException();
	}

	/**
	 * Adjust the given bounds so origin and size are multiples of the default base
	 * width and height.
	 *
	 * @param bounds the content bounds to snap, must not be {@code null}
	 * @return a new rectangle covering the content snapped to base-unit multiples
	 */
	public static Rectangle calculateModuloExtent(final Rectangle bounds) {
		return calculateModuloExtent(bounds, DEFAULT_BASE_WIDTH, DEFAULT_BASE_HEIGHT);
	}

	/**
	 * Adjust the given bounds so origin and size are multiples of the given base
	 * width and height.
	 *
	 * @param bounds   the content bounds to snap, must not be {@code null}
	 * @param baseUnit the grid unit to snap to, must be positive
	 * @return a new rectangle covering the content snapped to base-unit multiples
	 */
	public static Rectangle calculateModuloExtent(final Rectangle bounds, final int baseUnit) {
		return calculateModuloExtent(bounds, baseUnit, baseUnit);
	}

	/**
	 * Adjust the given bounds so origin and size are multiples of the given base
	 * width and height.
	 *
	 * @param bounds   the content bounds to snap, must not be {@code null}
	 * @param baseWidth  the horizontal grid unit, must be positive
	 * @param baseHeight the vertical grid unit, must be positive
	 * @return a new rectangle covering the content snapped to base-unit multiples
	 */
	public static Rectangle calculateModuloExtent(final Rectangle bounds, final int baseWidth, final int baseHeight) {
		final int x = calcAxisOrigin(bounds.x, baseWidth);
		final int y = calcAxisOrigin(bounds.y, baseHeight);
		final int width = calcAxisExtent(bounds.x, x, bounds.width, baseWidth);
		final int height = calcAxisExtent(bounds.y, y, bounds.height, baseHeight);
		return new Rectangle(x, y, width, height);
	}

	private static int calcAxisExtent(final int baseOrigin, final int newOrigin, final int sourceExtent,
			final int baseUnit) {
		final int startExtent = sourceExtent + baseOrigin - newOrigin;

		int newExtend = Math.ceilDiv(startExtent, baseUnit) * baseUnit;
		if (newExtend < (3 * baseUnit)) {
			newExtend = 3 * baseUnit;
		}
		return newExtend;
	}

	private static int calcAxisOrigin(final int axisPos, final int baseUnit) {
		return Math.floorDiv(axisPos, baseUnit) * baseUnit;
	}
}
