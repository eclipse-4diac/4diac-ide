/*******************************************************************************
 * Copyright (c) 2026 Dev
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Dev - initial implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.download;

import java.io.IOException;
import java.util.List;

import org.eclipse.fordiac.ide.library.Messages;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySource;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySourceStore;

public final class HttpLibraryDownloaderProvider implements ILibraryPackageDownloaderProvider {

	@Override
	public List<ILibraryPackageDownloader> getConfiguredDownloaders() {
		try {
			return HttpLibrarySourceStore.getDefault().load().stream()
					.<ILibraryPackageDownloader>map(HttpLibrarySource::createDownloader).toList();
		} catch (final IOException e) {
			throw new IllegalStateException(Messages.HttpLibrarySource_LoadFailed, e);
		}
	}
}
