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
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.uao;

import java.util.StringJoiner;

import org.eclipse.fordiac.ide.library.model.library.Attribute;
import org.eclipse.fordiac.ide.library.model.library.LibraryFactory;
import org.eclipse.fordiac.ide.library.model.library.Manifest;
import org.eclipse.fordiac.ide.library.model.library.util.LibraryValidator;
import org.eclipse.fordiac.ide.library.model.util.ManifestHelper;
import org.eclipse.fordiac.ide.library.model.util.VersionComparator;
import org.tempuri.library.mgmt.DependencyType;
import org.tempuri.library.mgmt.LibraryType;
import org.tempuri.library.mgmt.ManifestType;

public final class UaoTo4diacManifestConverter {

	private UaoTo4diacManifestConverter() {
		// util
	}

	public static Manifest convert(final ManifestType uaoManifest) {
		final Manifest m = ManifestHelper.createManifest("Library"); //$NON-NLS-1$

		final LibraryType lib = uaoManifest.getLibrary();
		if (lib != null && m.getProduct() != null) {
			final String symbolicName = requireSymbolicName(lib.getName());
			final String displayName = isBlank(lib.getDisplayName()) ? symbolicName : lib.getDisplayName().trim();
			final String version = lib.getVersion() == null ? "" : lib.getVersion().trim(); //$NON-NLS-1$
			if (!LibraryValidator.INSTANCE.validateVersionSimple(version, null, null)
					|| !VersionComparator.isValidRange(version)) {
				throw new IllegalArgumentException("Invalid UAO library version for " + symbolicName + ": " + version); //$NON-NLS-1$ //$NON-NLS-2$
			}

			m.getProduct().setSymbolicName(symbolicName);
			m.getProduct().setName(displayName);
			m.getProduct().setComment(lib.getComment());
			m.getProduct().getVersionInfo().setVersion(version);

			addAttr(m, "UAO.Vendor", lib.getVendor()); //$NON-NLS-1$
			if (lib.getReadMe() != null) {
				addAttr(m, "UAO.ReadMe.Path", lib.getReadMe().getPath()); //$NON-NLS-1$
			}
			if (lib.getLicense() != null) {
				addAttr(m, "UAO.License.Identifier", lib.getLicense().getIdentifier()); //$NON-NLS-1$
				addAttr(m, "UAO.License.Path", lib.getLicense().getPath()); //$NON-NLS-1$
			}
			if (lib.getSources() != null && lib.getSources().getPath() != null
					&& !lib.getSources().getPath().isEmpty()) {
				final StringJoiner sj = new StringJoiner(";"); //$NON-NLS-1$
				lib.getSources().getPath().forEach(p -> {
					if (p != null && !p.isBlank()) {
						sj.add(p.trim());
					}
				});
				addAttr(m, "UAO.Sources", sj.toString()); //$NON-NLS-1$
			}
		}

		// dependencies
		if (uaoManifest.getDependencies() != null && uaoManifest.getDependencies().getDependency() != null) {
			for (final DependencyType d : uaoManifest.getDependencies().getDependency()) {
				final String name = requireSymbolicName(d.getName());
				final String version = d.getVersion() == null ? "" : d.getVersion().trim(); //$NON-NLS-1$
				if (!LibraryValidator.INSTANCE.validateVersionRange(version, null, null)
						|| !VersionComparator.isValidRange(version)) {
					throw new IllegalArgumentException("Invalid UAO dependency version for " + name + ": " + version); //$NON-NLS-1$ //$NON-NLS-2$
				}
				ManifestHelper.addDependency(m, ManifestHelper.createRequired(name, version));
			}
		}

		return m;
	}

	private static void addAttr(final Manifest m, final String name, final String value) {
		if (isBlank(value) || m.getProduct() == null) {
			return;
		}
		final Attribute a = LibraryFactory.eINSTANCE.createAttribute();
		a.setName(name);
		a.setType("String"); //$NON-NLS-1$
		a.setValue(value.trim());
		m.getProduct().getAttribute().add(a);
	}

	private static boolean isBlank(final String s) {
		return s == null || s.trim().isEmpty();
	}

	private static String requireSymbolicName(final String name) {
		final String symbolicName = name == null ? "" : name.trim(); //$NON-NLS-1$
		if (!LibraryValidator.INSTANCE.validateSymbolicName(symbolicName, null, null)) {
			throw new IllegalArgumentException("Invalid UAO library symbolic name: " + symbolicName); //$NON-NLS-1$
		}
		return symbolicName;
	}
}
