/*******************************************************************************
 * Copyright (c) 2025 Primetals Technologies Austria GmbH, MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner - initial API and implementation and/or initial documentation
 *   Andrii Kozhushko - preference to read manifests from archives
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.preferences;

import org.eclipse.core.runtime.preferences.AbstractPreferenceInitializer;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;

public class PreferenceInitializer extends AbstractPreferenceInitializer {

	@Override
	public void initializeDefaultPreferences() {
		final IEclipsePreferences preferences = DefaultScope.INSTANCE
				.getNode(LibraryPreferenceConstants.LIBRARY_PREFERENCES_ID);

		preferences.putBoolean(LibraryPreferenceConstants.FORCE_LOAD_DEPENDENCIES, false);
		preferences.putBoolean(LibraryPreferenceConstants.DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST, false);
	}
}
