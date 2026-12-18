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
 *   Dev - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.typemanagement.refactoring;

import java.text.MessageFormat;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.IPath;
import org.eclipse.fordiac.ide.model.typelibrary.DocumentationAssetHelper;
import org.eclipse.fordiac.ide.typemanagement.Messages;
import org.eclipse.ltk.core.refactoring.RefactoringStatus;
import org.eclipse.ltk.core.refactoring.participants.RefactoringProcessor;

public final class DocumentationAssetRefactoring {

	public static IFolder getAssets(final IResource resource, final RefactoringProcessor processor) {
		if (resource instanceof final IFile file) {
			final IFolder assets = DocumentationAssetHelper.getDocumentationAssetFolder(file);
			if (assets.exists()) {
				for (final Object element : processor.getElements()) {
					if (element instanceof final IResource selected
							&& selected.getFullPath().isPrefixOf(assets.getFullPath())) {
						return null;
					}
				}
				return assets;
			}
		}
		return null;
	}

	public static void checkDestination(final IFolder assets, final IContainer parent, final String typeName,
			final RefactoringStatus status) {
		if (assets == null) {
			return;
		}
		final IFile type = parent.getFile(IPath.fromOSString(typeName));
		final IFolder target = DocumentationAssetHelper.getDocumentationAssetFolder(type);
		final IResource existing = parent.findMember(target.getName());
		final var location = target.getLocationURI();
		final boolean fileAtDestination = location != null
				&& java.util.Arrays.stream(parent.getWorkspace().getRoot().findFilesForLocationURI(location,
						IContainer.INCLUDE_HIDDEN | IContainer.INCLUDE_TEAM_PRIVATE_MEMBERS))
						.anyMatch(file -> parent.equals(file.getParent()) && file.exists());
		if (fileAtDestination || (existing != null && !existing.equals(assets))
				|| assets.getFullPath().isPrefixOf(parent.getFullPath())) {
			status.addFatalError(
					MessageFormat.format(Messages.DocumentationAssets_InvalidDestination, target.getFullPath()));
		}
	}

	private DocumentationAssetRefactoring() {
		throw new UnsupportedOperationException();
	}
}
