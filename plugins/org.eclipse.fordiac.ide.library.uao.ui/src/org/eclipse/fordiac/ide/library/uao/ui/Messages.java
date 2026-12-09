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
package org.eclipse.fordiac.ide.library.uao.ui;

import org.eclipse.osgi.util.NLS;

public class Messages extends NLS {
	private static final String BUNDLE_NAME = "plugin"; //$NON-NLS-1$

	public static String UAOLibraryImportWizard_Title;
	public static String UAOLibraryImportWizard_Description;
	public static String UAOLibraryImportWizard_ImportFailed;
	public static String UAOLibraryImportWizardPage_ModuleFolder;
	public static String UAOLibraryImportWizardPage_Browse;
	public static String UAOLibraryImportWizardPage_SelectModuleFolder;
	public static String UAOLibraryImportWizardPage_NoFolderSelected;
	public static String UAOLibraryImportWizardPage_SelectExistingFolder;
	public static String UAOLibraryImportWizardPage_ManifestNotLoaded;
	public static String UAOLibraryImportWizardPage_ManifestExpected;
	public static String UAOLibraryImportWizardPage_ManifestLoaded;
	public static String UAOLibraryImportWizardPage_NoTargetProject;
	public static String UAOLibraryImportWizardPage_LibraryImport;
	public static String UAOLibraryImportWizardPage_OperationCancelled;

	static {
		// initialize resource bundle
		NLS.initializeMessages(BUNDLE_NAME, Messages.class);
	}

	private Messages() {
		// empty private constructor
	}
}
