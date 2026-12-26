/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Mario Kastner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.model.typelibrary;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.runtime.IPath;

public final class DocumentationAssetHelper {

	public static String getDocumentationAssetFolderName(final String typeFileName) {
		return "." + typeFileName + TypeLibraryTags.DOCUMENTATION_ASSET_FOLDER_SUFFIX; //$NON-NLS-1$
	}

	public static IFolder getDocumentationAssetFolder(final IFile file) {
		final var parent = file.getParent();
		final IFolder folder = parent.getFolder(IPath.fromOSString(getDocumentationAssetFolderName(file.getName())));
		if (folder.exists()) {
			return folder;
		}
		final var location = folder.getLocationURI();
		if (location != null) {
			final var root = file.getWorkspace().getRoot();
			for (final var candidate : root.findContainersForLocationURI(location,
					IContainer.INCLUDE_HIDDEN | IContainer.INCLUDE_TEAM_PRIVATE_MEMBERS)) {
				if (candidate instanceof final IFolder existing && parent.equals(existing.getParent())
						&& existing.getName().equalsIgnoreCase(folder.getName()) && existing.exists()) {
					return existing;
				}
			}
		}
		return folder;
	}

	private DocumentationAssetHelper() {
		throw new UnsupportedOperationException();
	}
}
