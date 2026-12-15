/*******************************************************************************
 * Copyright (c) 2026 Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.uao;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.fordiac.ide.library.uao.model.mgmt.DocumentRoot;
import org.eclipse.fordiac.ide.library.uao.model.mgmt.ManifestType;
import org.eclipse.fordiac.ide.library.uao.model.mgmt.MgmtPackage;
import org.eclipse.fordiac.ide.library.uao.model.mgmt.util.MgmtResourceFactoryImpl;
import org.eclipse.fordiac.ide.model.util.XMLResourceOptions;

public final class UaoEmfManifestLoader {

	private static final String MANIFEST_FILE = "Manifest.mf"; //$NON-NLS-1$

	private UaoEmfManifestLoader() {
		// util
	}

	public static Optional<ManifestType> loadManifestType(final Path uaoFolder) {
		return loadRoot(uaoFolder).flatMap(UaoEmfManifestLoader::extractManifestType);
	}

	public static Optional<EObject> loadRoot(final Path uaoFolder) {
		if (uaoFolder == null || !Files.isDirectory(uaoFolder)) {
			return Optional.empty();
		}
		final Path mf = findManifestFile(uaoFolder);
		if (mf == null) {
			return Optional.empty();
		}

		final URI uri = URI.createFileURI(mf.toAbsolutePath().toString());
		final ResourceSet rs = new ResourceSetImpl();
		rs.getPackageRegistry().put(MgmtPackage.eNS_URI, MgmtPackage.eINSTANCE);
		rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put(uri.fileExtension(), new MgmtResourceFactoryImpl());
		final Resource res = rs.createResource(uri);

		try {
			res.load(XMLResourceOptions.DEFAULT_LOAD_OPTIONS);
		} catch (final Exception e) {
			return Optional.empty();
		}

		if (res.getContents().isEmpty()) {
			return Optional.empty();
		}
		return Optional.ofNullable(res.getContents().get(0));
	}

	private static Optional<ManifestType> extractManifestType(final EObject root) {
		if (root instanceof final ManifestType mt) {
			return Optional.of(mt);
		}
		if (root instanceof final DocumentRoot dr) {
			return Optional.ofNullable(dr.getManifest());
		}
		// fallback: scan contents
		for (final EObject o : root.eContents()) {
			if (o instanceof final ManifestType mt) {
				return Optional.of(mt);
			}
		}
		return Optional.empty();
	}

	private static Path findManifestFile(final Path folder) {
		final Path p = folder.resolve(MANIFEST_FILE);
		if (Files.isRegularFile(p)) {
			return p;
		}
		// case-insensitive fallback
		try (var ds = Files.newDirectoryStream(folder)) {
			for (final Path f : ds) {
				if (Files.isRegularFile(f) && MANIFEST_FILE.equalsIgnoreCase(f.getFileName().toString())) {
					return f;
				}
			}
		} catch (final Exception e) {
			// ignore
		}
		return null;
	}
}
