/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Anthropic Claude.
 * The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.internal;

/**
 * The part of the rules for the names of the entries of a library archive that
 * the installation and the catalogue apply alike: no parent segment
 * ({@code ..}) and no absolute name, see {@link #isUnsafe(String)}. An archive
 * with such an entry is not offered by the catalogue, as the installation
 * rejects it.
 *
 * <p>
 * The installation checks more than this: the resolved path of every entry has
 * to stay in the library store, there is one library folder with a valid name,
 * every entry has to be listed in the central directory, and the folder has to
 * be a library that can be imported. The catalogue does not repeat these
 * checks, so a version it offers can still be rejected by the installation.
 *
 * <p>
 * This class is not API.
 */
public final class ArchiveEntryNames {

	/**
	 * An entry name with a parent segment ({@code ..}) is never valid: after the
	 * normalization it could name a folder of another library. The same holds for
	 * an absolute name. Archives written on Windows may separate the names with a
	 * backslash, so both separators are taken as such.
	 *
	 * @param name the name of the entry as it is stored in the archive
	 */
	public static boolean isUnsafe(final String name) {
		final String slashed = name.replace('\\', '/');
		if (slashed.startsWith("/") || (slashed.length() > 1 && slashed.charAt(1) == ':')) { //$NON-NLS-1$
			return true; // an absolute name is not relative to the library store either
		}
		for (final String segment : slashed.split("/")) { //$NON-NLS-1$
			if ("..".equals(segment)) { //$NON-NLS-1$
				return true;
			}
		}
		return false;
	}

	private ArchiveEntryNames() {
		// not to be instantiated
	}
}
