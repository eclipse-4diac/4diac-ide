/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.eclipse.fordiac.ide.library.LibraryManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * The cycles of a graph of library requirements: the results for large graphs
 * in a short time, and the same results as the all-pairs search that was used
 * before (kept here as the oracle) for random graphs.
 */
class LibraryCyclesTest {

	private static String name(final String prefix, final int index) {
		return String.format("%s%05d", prefix, Integer.valueOf(index)); //$NON-NLS-1$
	}

	private static void edge(final Map<String, Set<String>> graph, final String from, final String to) {
		graph.computeIfAbsent(from, _ -> new TreeSet<>()).add(to);
	}

	private static void chain(final Map<String, Set<String>> graph, final String prefix, final int size) {
		for (int i = 0; i + 1 < size; i++) {
			edge(graph, name(prefix, i), name(prefix, i + 1));
		}
	}

	private static void ring(final Map<String, Set<String>> graph, final String prefix, final int size) {
		chain(graph, prefix, size);
		edge(graph, name(prefix, size - 1), name(prefix, 0));
	}

	private static List<String> names(final String prefix, final int size) {
		return IntStream.range(0, size).mapToObj(i -> name(prefix, i)).toList();
	}

	// the class under test is package private, so it is called by reflection
	private static Object invoke(final String method, final Class<?>[] types, final Object... arguments) {
		try {
			final Method result = Class.forName("org.eclipse.fordiac.ide.library.LibraryCycles", false, //$NON-NLS-1$
					LibraryManager.class.getClassLoader()).getDeclaredMethod(method, types);
			result.setAccessible(true);
			return result.invoke(null, arguments);
		} catch (final ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Set<String>> requirementsOnCycles(final Map<String, Set<String>> graph) {
		return (Map<String, Set<String>>) invoke("requirementsOnCycles", new Class<?>[] { Map.class }, graph); //$NON-NLS-1$
	}

	@SuppressWarnings("unchecked")
	private static List<List<String>> upstreamCycles(final Map<String, Set<String>> graph,
			final Predicate<List<String>> wanted) {
		return (List<List<String>>) invoke("upstreamCycles", new Class<?>[] { Map.class, Predicate.class }, graph, //$NON-NLS-1$
				wanted);
	}

	@Test
	@Timeout(10)
	void testChainOfFourThousandLibrariesHasNoCycle() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		chain(graph, "c", 4000); //$NON-NLS-1$
		assertTrue(upstreamCycles(graph, _ -> true).isEmpty());
		assertTrue(requirementsOnCycles(graph).isEmpty());
	}

	@Test
	@Timeout(10)
	void testRingOfTwoThousandLibrariesIsOneCycle() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		ring(graph, "r", 2000); //$NON-NLS-1$
		assertEquals(List.of(names("r", 2000)), upstreamCycles(graph, _ -> true)); //$NON-NLS-1$
		assertEquals(graph.toString(), requirementsOnCycles(graph).toString());
	}

	@Test
	@Timeout(10)
	void testOnlyTheRingInFrontOfABridgeIsUpstream() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		ring(graph, "a", 1000); //$NON-NLS-1$
		ring(graph, "b", 1000); //$NON-NLS-1$
		edge(graph, name("a", 500), name("b", 0)); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(names("a", 1000)), upstreamCycles(graph, _ -> true)); //$NON-NLS-1$
		// the bridge is no cycle
		assertEquals(2000, requirementsOnCycles(graph).values().stream().mapToInt(Set::size).sum());
		// a ring that is not wanted does not hide the one behind it
		assertEquals(List.of(names("b", 1000)), //$NON-NLS-1$
				upstreamCycles(graph, cycle -> cycle.get(0).startsWith("b"))); //$NON-NLS-1$
	}

	@Test
	@Timeout(10)
	void testRingBehindALibraryThatIsNoCycleIsNotUpstream() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		ring(graph, "a", 3); //$NON-NLS-1$
		ring(graph, "b", 3); //$NON-NLS-1$
		edge(graph, name("a", 1), "middle"); //$NON-NLS-1$ //$NON-NLS-2$
		edge(graph, "middle", name("b", 2)); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(names("a", 3)), upstreamCycles(graph, _ -> true)); //$NON-NLS-1$
	}

	@Test
	@Timeout(10)
	void testLibraryThatRequiresItselfIsACycleButNotARequirementOnACycle() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		edge(graph, "x", "x"); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(List.of("x")), upstreamCycles(graph, _ -> true)); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(requirementsOnCycles(graph).isEmpty());
	}

	@Test
	@Timeout(10)
	void testSelfRequirementInsideARingIsKept() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		ring(graph, "r", 3); //$NON-NLS-1$
		edge(graph, name("r", 1), name("r", 1)); //$NON-NLS-1$
		assertEquals(graph.toString(), requirementsOnCycles(graph).toString());
	}

	@Test
	@Timeout(10)
	void testRingWithTailsOnBothSides() {
		final Map<String, Set<String>> graph = new TreeMap<>();
		ring(graph, "r", 1500); //$NON-NLS-1$
		chain(graph, "in", 2000); //$NON-NLS-1$
		edge(graph, name("in", 1999), name("r", 7)); //$NON-NLS-1$ //$NON-NLS-2$
		edge(graph, name("r", 9), name("out", 0)); //$NON-NLS-1$ //$NON-NLS-2$
		chain(graph, "out", 2000); //$NON-NLS-1$
		assertEquals(List.of(names("r", 1500)), upstreamCycles(graph, _ -> true)); //$NON-NLS-1$
		final Map<String, Set<String>> cyclic = requirementsOnCycles(graph);
		assertEquals(1500, cyclic.values().stream().mapToInt(Set::size).sum());
		assertTrue(cyclic.keySet().stream().allMatch(name -> name.startsWith("r"))); //$NON-NLS-1$
	}

	@Test
	@Timeout(60)
	void testSameResultsAsTheAllPairsSearchForRandomGraphs() {
		final Random random = new Random(4711);
		for (int round = 0; round < 3000; round++) {
			final int size = 1 + random.nextInt(14);
			final double density = 0.03 + random.nextDouble() * 0.3;
			final double selfLoops = random.nextBoolean() ? 0 : 0.15;
			final Map<String, Set<String>> graph = new TreeMap<>();
			for (int from = 0; from < size; from++) {
				for (int to = 0; to < size; to++) {
					if (from == to ? random.nextDouble() < selfLoops : random.nextDouble() < density / 2) {
						edge(graph, name("n", from), name("n", to)); //$NON-NLS-1$
					}
				}
			}
			final String info = "round " + round + " " + graph; //$NON-NLS-1$ //$NON-NLS-2$
			assertEquals(Oracle.requirementsOnCycles(graph).toString(),
					requirementsOnCycles(graph).toString(), info);
			final Set<String> some = IntStream.range(0, size).filter(_ -> random.nextBoolean())
					.mapToObj(i -> name("n", i)).collect(Collectors.toSet()); //$NON-NLS-1$
			final List<Predicate<List<String>>> filters = List.of(_ -> true,
					cycle -> cycle.stream().anyMatch(some::contains), cycle -> cycle.size() > 1, _ -> false);
			for (final Predicate<List<String>> filter : filters) {
				assertEquals(Oracle.upstreamCycles(graph, filter).toString(),
						upstreamCycles(graph, filter).toString(), info + " " + some); //$NON-NLS-1$
			}
		}
	}

	/** The all-pairs search of the library manager before the components. */
	private static final class Oracle {

		static Map<String, Set<String>> requirementsOnCycles(final Map<String, Set<String>> current) {
			final Map<String, Set<String>> reach = new HashMap<>();
			current.keySet().forEach(name -> reach.put(name, reachable(current, name).keySet()));
			final Map<String, Set<String>> graph = new TreeMap<>();
			current.forEach((name, others) -> others.stream()
					.filter(other -> reach.getOrDefault(other, Set.of()).contains(name))
					.forEach(other -> graph.computeIfAbsent(name, _ -> new TreeSet<>()).add(other)));
			return graph;
		}

		static List<List<String>> upstreamCycles(final Map<String, Set<String>> graph,
				final Predicate<List<String>> relevant) {
			final Map<String, Set<String>> cyclic = withoutEnds(graph);
			final Map<String, Set<String>> reach = new TreeMap<>();
			cyclic.keySet().forEach(name -> reach.put(name, reachable(cyclic, name).keySet()));
			final List<List<String>> cycles = new ArrayList<>();
			final Set<String> listed = new HashSet<>();
			reach.forEach((name, reached) -> {
				if ((reached.contains(name) || cyclic.get(name).contains(name)) && listed.add(name)) {
					final List<String> cycle = Stream
							.concat(Stream.of(name),
									reached.stream()
											.filter(other -> reach.getOrDefault(other, Set.of()).contains(name)))
							.distinct().sorted().toList();
					listed.addAll(cycle);
					cycles.add(cycle);
				}
			});
			final List<List<String>> wanted = cycles.stream().filter(relevant).toList();
			return wanted.stream()
					.filter(cycle -> wanted.stream()
							.noneMatch(other -> other != cycle && reach.get(other.get(0)).contains(cycle.get(0))))
					.toList();
		}

		static Map<String, Set<String>> withoutEnds(final Map<String, Set<String>> graph) {
			final Map<String, Set<String>> requires = new HashMap<>();
			final Map<String, Set<String>> requiredBy = new HashMap<>();
			graph.forEach((name, others) -> others.forEach(other -> {
				requires.computeIfAbsent(name, _ -> new HashSet<>()).add(other);
				requiredBy.computeIfAbsent(other, _ -> new HashSet<>()).add(name);
			}));
			final Deque<String> todo = new ArrayDeque<>();
			Stream.concat(requires.keySet().stream(), requiredBy.keySet().stream()).distinct()
					.filter(name -> !requires.containsKey(name) || !requiredBy.containsKey(name)).forEach(todo::add);
			final Set<String> removed = new HashSet<>();
			while (!todo.isEmpty()) {
				final String name = todo.poll();
				if (removed.add(name)) {
					for (final String other : requires.getOrDefault(name, Set.of())) {
						final Set<String> others = requiredBy.get(other);
						others.remove(name);
						if (others.isEmpty()) {
							todo.add(other);
						}
					}
					for (final String other : requiredBy.getOrDefault(name, Set.of())) {
						final Set<String> others = requires.get(other);
						others.remove(name);
						if (others.isEmpty()) {
							todo.add(other);
						}
					}
				}
			}
			final Map<String, Set<String>> remaining = new TreeMap<>();
			graph.forEach((name, others) -> {
				if (!removed.contains(name)) {
					remaining.put(name, others.stream().filter(other -> !removed.contains(other))
							.collect(Collectors.toCollection(TreeSet::new)));
				}
			});
			return remaining;
		}

		static Map<String, String> reachable(final Map<String, Set<String>> graph, final String start) {
			final Map<String, String> from = new LinkedHashMap<>();
			final Deque<String> todo = new ArrayDeque<>(List.of(start));
			while (!todo.isEmpty()) {
				final String current = todo.poll();
				for (final String next : graph.getOrDefault(current, Set.of())) {
					if (!next.equals(current) && from.putIfAbsent(next, current) == null) {
						todo.add(next);
					}
				}
			}
			return from;
		}

		private Oracle() {
			throw new UnsupportedOperationException();
		}
	}
}
