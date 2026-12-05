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

public class LibraryPreferenceConstants {
	public static final String LIBRARY_PREFERENCES_ID = "org.eclipse.fordiac.ide.library"; //$NON-NLS-1$

	public static final String FORCE_LOAD_DEPENDENCIES = "ForceLoadDependencies"; //$NON-NLS-1$

	/**
	 * Download the archive of a library version to read its manifest if the
	 * manifest is not offered next to the archive (default: off, archives can be
	 * large). A version without a valid manifest is not offered in the remote
	 * library catalogue.
	 */
	public static final String DOWNLOAD_ARCHIVE_WITHOUT_MANIFEST = "DownloadArchiveWithoutManifest"; //$NON-NLS-1$

	private LibraryPreferenceConstants() {
	}
}
