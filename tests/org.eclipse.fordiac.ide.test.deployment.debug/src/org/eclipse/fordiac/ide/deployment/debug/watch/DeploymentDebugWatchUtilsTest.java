/*******************************************************************************
 * Copyright (c) 2026 Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.deployment.debug.watch;

import static org.eclipse.fordiac.ide.deployment.debug.snapshot.SnapshotTestModel.FB_NAME;
import static org.eclipse.fordiac.ide.deployment.debug.snapshot.SnapshotTestModel.addToResource;
import static org.eclipse.fordiac.ide.deployment.debug.snapshot.SnapshotTestModel.createEdgeFBType;
import static org.eclipse.fordiac.ide.deployment.debug.snapshot.SnapshotTestModel.createFB;
import static org.eclipse.fordiac.ide.deployment.debug.snapshot.SnapshotTestModel.createInternalFB;
import static org.eclipse.fordiac.ide.deployment.debug.snapshot.SnapshotTestModel.createSimpleFBType;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.fordiac.ide.model.libraryElement.FB;
import org.eclipse.fordiac.ide.model.libraryElement.SimpleFBType;
import org.junit.jupiter.api.Test;

class DeploymentDebugWatchUtilsTest {

	@Test
	void internalElementsBelongToTheType() {
		final SimpleFBType type = createSimpleFBType();
		final FB trig = createInternalFB("trig", createEdgeFBType()); //$NON-NLS-1$
		type.getInternalFbs().add(trig);

		assertTrue(DeploymentDebugWatchUtils.isContainedInFBType(trig));
		assertTrue(DeploymentDebugWatchUtils.isContainedInFBType(trig.getInterface().getInputVars().getFirst()));
		assertTrue(DeploymentDebugWatchUtils.isContainedInFBType(type.getInternalVars().getFirst()));
	}

	@Test
	void elementsOfAResourceDoNotBelongToAType() {
		final FB fb = createFB(FB_NAME, createSimpleFBType());
		fb.setInterface(fb.getType().getInterfaceList().instanceCopy());
		addToResource(fb);

		assertFalse(DeploymentDebugWatchUtils.isContainedInFBType(fb));
		assertFalse(DeploymentDebugWatchUtils.isContainedInFBType(fb.getInterface().getInputVars().getFirst()));
	}
}
