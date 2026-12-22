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
package org.eclipse.fordiac.ide.library;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Cycles in a graph of library requirements, found with the strongly connected
 * components of the graph (iterative algorithm of Tarjan, linear in the size of
 * the graph, no recursion, so that long chains and large rings are no problem).
 *
 * <p>
 * A graph maps the name of a library to the names of the libraries it requires.
 * A library that only occurs as a requirement is part of the graph as well.
 */
public final class LibraryCycles {

	/**
	 * The strongly connected components of a graph in a form that can be asked for
	 * members and edges.
	 */
	private static final class Components {
		private final List<String> names;
		private final int[][] edges;
		private final int[] component;
		private final Map<String, Integer> index = new HashMap<>();
		private final List<List<String>> members = new ArrayList<>();
		private final List<List<Integer>> nodes = new ArrayList<>();

		private Components(final Map<String, Set<String>> graph) {
			final Set<String> all = new TreeSet<>(graph.keySet());
			graph.values().forEach(all::addAll);
			names = new ArrayList<>(all);
			for (int i = 0; i < names.size(); i++) {
				index.put(names.get(i), Integer.valueOf(i));
			}
			edges = new int[names.size()][];
			for (int i = 0; i < edges.length; i++) {
				edges[i] = graph.getOrDefault(names.get(i), Set.of()).stream().mapToInt(index::get).toArray();
			}
			component = new int[names.size()];
			search();
			// the names are sorted, so the members are
			for (int i = 0; i < names.size(); i++) {
				members.get(component[i]).add(names.get(i));
				nodes.get(component[i]).add(Integer.valueOf(i));
			}
		}

		/**
		 * Tarjan with an explicit stack. The components are numbered in the order in
		 * which they are completed, so that a component is numbered higher than every
		 * component it requires.
		 */
		private void search() {
			final int size = names.size();
			final int[] number = new int[size];
			final int[] low = new int[size];
			final boolean[] open = new boolean[size];
			final int[] stack = new int[size];
			final int[] callNode = new int[size];
			final int[] callEdge = new int[size];
			Arrays.fill(number, -1);
			int counter = 0;
			int top = 0;
			for (int root = 0; root < size; root++) {
				if (number[root] >= 0) {
					continue;
				}
				int calls = 0;
				number[root] = counter;
				low[root] = counter++;
				stack[top++] = root;
				open[root] = true;
				callNode[calls] = root;
				callEdge[calls++] = 0;
				while (calls > 0) {
					final int node = callNode[calls - 1];
					if (callEdge[calls - 1] < edges[node].length) {
						final int next = edges[node][callEdge[calls - 1]++];
						if (number[next] < 0) {
							number[next] = counter;
							low[next] = counter++;
							stack[top++] = next;
							open[next] = true;
							callNode[calls] = next;
							callEdge[calls++] = 0;
						} else if (open[next]) {
							low[node] = Math.min(low[node], number[next]);
						}
					} else {
						calls--;
						if (low[node] == number[node]) {
							final int id = members.size();
							members.add(new ArrayList<>());
							nodes.add(new ArrayList<>());
							int member;
							do {
								member = stack[--top];
								open[member] = false;
								component[member] = id;
							} while (member != node);
						}
						if (calls > 0) {
							final int parent = callNode[calls - 1];
							low[parent] = Math.min(low[parent], low[node]);
						}
					}
				}
			}
		}

		private int componentOf(final String name) {
			final Integer position = index.get(name);
			return position == null ? -1 : component[position.intValue()];
		}

		private boolean isCycle(final int id) {
			if (members.get(id).size() > 1) {
				return true;
			}
			final int node = nodes.get(id).get(0).intValue();
			return Arrays.stream(edges[node]).anyMatch(other -> other == node);
		}
	}

	/**
	 * The requirements of the graph that are on a cycle of two or more libraries:
	 * only those where the required library also requires the library, directly or
	 * over other libraries. A requirement of a library on itself is only kept if
	 * the library is on such a cycle.
	 */
	public static Map<String, Set<String>> requirementsOnCycles(final Map<String, Set<String>> graph) {
		final Components components = new Components(graph);
		final Map<String, Set<String>> result = new TreeMap<>();
		graph.forEach((name, others) -> {
			final int id = components.componentOf(name);
			others.stream()
					.filter(other -> components.componentOf(other) == id
							&& (!other.equals(name) || components.members.get(id).size() > 1))
					.forEach(other -> result.computeIfAbsent(name, _ -> new TreeSet<>()).add(other));
		});
		return result;
	}

	/**
	 * The libraries that are on a cycle: the strongly connected components that
	 * contain a cycle (two or more libraries, or one that requires itself) and
	 * cannot be reached from another such component that is wanted, each sorted by
	 * name, ordered by their first name. A cycle behind another one may be caused
	 * by the libraries of the first cycle, so only the ones in front are listed.
	 *
	 * @param graph  the requirements
	 * @param wanted which cycles are wanted, the cycle is given sorted by name
	 */
	public static List<List<String>> upstreamCycles(final Map<String, Set<String>> graph,
			final Predicate<List<String>> wanted) {
		final Components components = new Components(graph);
		final int count = components.members.size();
		final boolean[] isWanted = new boolean[count];
		for (int id = 0; id < count; id++) {
			isWanted[id] = components.isCycle(id) && wanted.test(components.members.get(id));
		}
		// a component is numbered higher than every component it requires, so going
		// down passes every library before the libraries it requires
		final boolean[] fromWanted = isWanted.clone();
		final boolean[] reached = new boolean[count];
		for (int id = count - 1; id >= 0; id--) {
			if (fromWanted[id]) {
				for (final Integer node : components.nodes.get(id)) {
					for (final int other : components.edges[node.intValue()]) {
						final int otherId = components.component[other];
						if (otherId != id) {
							reached[otherId] = true;
							fromWanted[otherId] = true;
						}
					}
				}
			}
		}
		final List<List<String>> result = new ArrayList<>();
		for (int id = 0; id < count; id++) {
			if (isWanted[id] && !reached[id]) {
				result.add(components.members.get(id));
			}
		}
		result.sort(Comparator.comparing(cycle -> cycle.get(0)));
		return result;
	}

	private LibraryCycles() {
		throw new UnsupportedOperationException();
	}
}
