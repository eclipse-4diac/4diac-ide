/*******************************************************************************
 * Copyright (c) 2026 Kaavya Manimathavan.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Kaavya Manimathavan - initial API and implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.typemanagement.tests;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;

import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.fordiac.ide.structuredtextcore.ui.refactoring.STCoreMoveResourceParticipant;
import org.eclipse.ltk.core.refactoring.participants.MoveArguments;
import org.eclipse.xtext.ui.refactoring.ui.SyncUtil;
import org.junit.jupiter.api.Test;

class STCoreMoveResourceParticipantTest {

	@Test
	void cancellationDuringSyncIsPropagatedFromCheckConditions() throws Exception {
		final TestParticipant participant = new TestParticipant();

		final Field syncUtilField = STCoreMoveResourceParticipant.class.getDeclaredField("syncUtil");
		syncUtilField.setAccessible(true);
		syncUtilField.set(participant, new CancelingSyncUtil());

		assertTrue(participant.initializeForTest());
		assertThrows(OperationCanceledException.class, () -> participant.checkConditions(null, null));
	}

	private static class TestParticipant extends STCoreMoveResourceParticipant {

		boolean initializeForTest() {
			// Xtext requires move arguments and the element to be initialized separately.
			super.initialize(new MoveArguments(new Object(), true));
			return super.initialize(new Object());
		}
	}

	private static class CancelingSyncUtil extends SyncUtil {

		@Override
		public void totalSync(final boolean a, final boolean b, final boolean c) {
			throw new OperationCanceledException();
		}
	}
}
