/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH, MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner - initial API and implementation and/or initial documentation
 *   Andrii Kozhushko - visit a dependency again only if it changed
 *******************************************************************************/
package org.eclipse.fordiac.ide.library;

import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.osgi.framework.VersionRange;

class DependencyNode {
	private final String symbolicName;
	private VersionRange range;
	private final Map<String, VersionRange> causes;
	private boolean changed;
	private boolean valid;

	public DependencyNode(final String symbolicName) {
		this.symbolicName = symbolicName;
		range = LibraryManager.ALL_RANGE;
		causes = new HashMap<>();
		changed = true;
	}

	public DependencyNode(final String symbolicName, final String causeName, final VersionRange causeRange) {
		this(symbolicName);
		causes.put(causeName, causeRange);
		recalculate();
	}

	public String getSymbolicName() {
		return symbolicName;
	}

	public VersionRange getRange() {
		return range;
	}

	public boolean isChanged() {
		return changed;
	}

	public Map<String, VersionRange> getCauses() {
		return causes;
	}

	public boolean putCause(final String causeName, final VersionRange causeRange) {
		causes.put(causeName, causeRange);
		return recalculate();
	}

	public boolean removeCause(final String causeName) {
		causes.remove(causeName);
		return recalculate();
	}

	/** The node was visited with its current range and causes. */
	public void resetChanged() {
		changed = false;
	}

	public boolean isValid() {
		return !causes.isEmpty() && !range.isEmpty();
	}

	public boolean isRangeEmpty() {
		return range.isEmpty();
	}

	public String getCauseMessage() {
		return getCauses().entrySet().stream().map(entry -> {
			if (entry.getValue().isExact()) {
				return MessageFormat.format(" - {0} requires version {1}", entry.getKey(), //$NON-NLS-1$
						VersionComparator.formatVersionRange(entry.getValue()));
			}
			return MessageFormat.format(" - {0} requires a version in range {1}", entry.getKey(), //$NON-NLS-1$
					VersionComparator.formatVersionRange(entry.getValue()));
		}).collect(Collectors.joining(System.lineSeparator()));
	}

	public boolean recalculate() {
		VersionRange calc = LibraryManager.ALL_RANGE;
		for (final VersionRange r : causes.values()) {
			calc = calc.intersection(r);
		}
		final boolean rangeChanged = !range.equals(calc);
		range = calc;
		// a node that becomes needed or not needed has to be visited again, also if the
		// range stays the same
		if (rangeChanged || valid != isValid()) {
			changed = true;
		}
		valid = isValid();
		return rangeChanged;
	}
}
