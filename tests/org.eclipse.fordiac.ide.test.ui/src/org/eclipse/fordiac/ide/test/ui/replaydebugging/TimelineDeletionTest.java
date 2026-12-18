/*******************************************************************************
 * Copyright (c) 2026 Jenil
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely AI-generated.
 * The AI-generated portions are made available under CC0-1.0.
 * Assisted-by: OpenAI Codex (GPT-6)
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.ui.replaydebugging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.fordiac.ide.debug.replaydebugging.core.DataPointChange;
import org.eclipse.fordiac.ide.debug.replaydebugging.core.DatapointsState;
import org.eclipse.fordiac.ide.debug.replaydebugging.core.EventChange;
import org.eclipse.fordiac.ide.debug.replaydebugging.core.ReplayNavigator;
import org.eclipse.fordiac.ide.debug.replaydebugging.core.ReplayNavigator.EventPosition;
import org.eclipse.fordiac.ide.debug.replaydebugging.core.Timeline;
import org.eclipse.fordiac.ide.debug.replaydebugging.ui.command.DeleteEventsCommand;
import org.eclipse.gef.commands.CommandStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("nls")
class TimelineDeletionTest {

	private ReplayNavigator navigator;
	private Timeline root;

	@BeforeEach
	void createHistory() {
		final var initial = new DatapointsState();
		initial.put("X", "0");
		initial.put("Y", "0");
		navigator = new ReplayNavigator(new ReplayNavigator.Identifier("system", "device", "resource"), initial,
				List.of(new DataPointChange("X", "0", "0")));
		root = navigator.getRootTimeline();
		navigator.markCurrentStateAsNotDeletable();
		navigator.addEventChange(List.of(new DataPointChange("X", "0", "1")));
		navigator.addEventChange(List.of(new DataPointChange("X", "1", "2"), new DataPointChange("Y", "0", "1")));
	}

	private Timeline branchAt(final Timeline parent, final int index, final String value) {
		navigator.moveToEvent(new EventPosition(parent, index));
		navigator.addEventChange(List.of(new DataPointChange("X", navigator.getCurrentState().get("X"), value)));
		return navigator.getCurrentEventPosition().timeline();
	}

	private void assertAtSurvivingRootEvent() {
		assertEquals(new EventPosition(root, 0), navigator.getCurrentEventPosition());
		assertEquals(Map.of("X", "0", "Y", "0"), navigator.getCurrentState());
		assertEquals(1, navigator.getAmountOfEvents());
		assertEquals(Set.of(0), root.getEventsThatTouch(List.of("X")));
		assertTrue(root.getEventsThatTouch(List.of("Y")).isEmpty());
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 2 })
	void deletesSuffixAndBranchesAtTheCut(final int childCount) {
		final var firstEvent = root.getEventChange(0);
		final var children = new ArrayList<Timeline>();
		for (int i = 0; i < childCount; i++) {
			children.add(branchAt(root, 1, "branch" + i));
		}

		root.removeEventsFrom(1);

		assertEquals(List.of(firstEvent), root.getEventsFrom(0));
		assertTrue(root.getSpawnedTimelines().isEmpty());
		for (final Timeline child : children) {
			assertNull(child.getParentTimeline());
		}
		assertAtSurvivingRootEvent();
	}

	@Test
	void removesGrandchildrenBeforeDetachingTheirParentAndTruncatingEvents() {
		final var suffix = root.getEventsFrom(1);
		final var child = branchAt(root, 1, "child");
		navigator.addEventChange(List.of(new DataPointChange("X", "child", "next")));
		final var first = branchAt(child, 0, "first");
		final var second = branchAt(child, 0, "second");
		final var spawnEvents = Map.of(first, child.getEventChange(0), second, child.getEventChange(0), child,
				root.getEventChange(1));
		final var removals = new ArrayList<Timeline>();
		final var removedEvents = new ArrayList<EventChange>();
		final var listener = new Timeline.StructureListener() {
			@Override
			public void timelineRemoved(final Timeline parent, final Timeline removed, final int spawnIndex) {
				assertSame(removed == child ? root : child, parent);
				assertSame(parent, removed.getParentTimeline());
				assertEquals(spawnIndex, parent.getSpawnedTimelineEventNumber(removed));
				assertSame(spawnEvents.get(removed), parent.getEventChange(spawnIndex));
				assertTrue(removed.getSpawnedTimelines().isEmpty());
				removals.add(removed);
			}

			@Override
			public void eventsRemoved(final Timeline timeline, final int start, final List<EventChange> changes) {
				assertSame(root, timeline);
				assertEquals(1, start);
				assertEquals(0, root.getMaxEventNumber());
				assertEquals(3, removals.size());
				assertTrue(root.getSpawnedTimelines().isEmpty());
				assertEquals(Set.of(0), root.getEventsThatTouch(List.of("X")));
				removedEvents.addAll(changes);
			}

			@Override
			public void eventAdded(final Timeline timeline) {
				// Only deletion notifications are relevant here.
			}

			@Override
			public void timelineSpawned(final Timeline timeline) {
				// Only deletion notifications are relevant here.
			}

			@Override
			public void timelineStateChanged(final Timeline timeline) {
				// Only deletion notifications are relevant here.
			}
		};
		root.addStructureListener(listener);
		child.addStructureListener(listener);

		root.removeEventsFrom(1);

		assertEquals(Set.of(first, second), Set.copyOf(removals.subList(0, 2)));
		assertSame(child, removals.getLast());
		for (final Timeline removed : removals) {
			assertNull(removed.getParentTimeline());
		}
		assertEquals(suffix, removedEvents);
		assertAtSurvivingRootEvent();
	}

	@Test
	void preservesEarlierBranchAndItsNavigatorPosition() {
		navigator.addEventChange(List.of(new DataPointChange("X", "2", "3")));
		final var removed = branchAt(root, 2, "removed");
		final var kept = branchAt(root, 0, "kept");
		final var prefix = root.getEventChange(0);

		root.removeEventsFrom(1);

		assertEquals(List.of(prefix), root.getEventsFrom(0));
		assertEquals(Set.of(kept), root.getSpawnedTimelines());
		assertSame(root, kept.getParentTimeline());
		assertNull(removed.getParentTimeline());
		assertEquals(new EventPosition(kept, 0), navigator.getCurrentEventPosition());
		assertEquals(Map.of("X", "kept", "Y", "0"), navigator.getCurrentState());
	}

	@Test
	void rejectsDeletionStartingInTheProtectedPrefix() {
		final var kept = branchAt(root, 1, "kept");
		final var history = root.getEventsFrom(0);

		root.removeEventsFrom(0);

		assertEquals(history, root.getEventsFrom(0));
		assertEquals(Set.of(kept), root.getSpawnedTimelines());
		assertEquals(Set.of(0, 1, 2), root.getEventsThatTouch(List.of("X")));
		assertEquals(new EventPosition(kept, 0), navigator.getCurrentEventPosition());
		assertEquals("kept", navigator.getCurrentState().get("X"));
	}

	@Test
	void undoesAndRedoesDeletionOfLinearHistory() {
		final var history = root.getEventsFrom(0);
		final var stack = new CommandStack();
		stack.execute(new DeleteEventsCommand(root, 1));
		assertEquals(history.subList(0, 1), root.getEventsFrom(0));
		assertAtSurvivingRootEvent();

		stack.undo();
		assertEquals(history, root.getEventsFrom(0));
		assertEquals(Set.of(0, 1, 2), root.getEventsThatTouch(List.of("X")));
		assertEquals(Set.of(2), root.getEventsThatTouch(List.of("Y")));
		navigator.moveToEvent(new EventPosition(root, 2));
		assertEquals(Map.of("X", "2", "Y", "1"), navigator.getCurrentState());

		stack.redo();
		assertEquals(history.subList(0, 1), root.getEventsFrom(0));
		assertAtSurvivingRootEvent();
	}
}
