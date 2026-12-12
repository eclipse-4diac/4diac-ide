/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Patrick Aigner
 *     - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.ui;

import org.eclipse.osgi.util.NLS;

@SuppressWarnings("squid:S3008") // tell sonar the java naming convention does not make sense for this class
public class Messages extends NLS {
	public static String HttpLibrarySources_Title;
	public static String HttpLibrarySources_Description;
	public static String HttpLibrarySources_Name;
	public static String HttpLibrarySources_Url;
	public static String HttpLibrarySources_Add;
	public static String HttpLibrarySources_Edit;
	public static String HttpLibrarySources_Remove;
	public static String HttpLibrarySources_SourceTitle;
	public static String HttpLibrarySources_SourceDescription;
	public static String HttpLibrarySources_Basic;
	public static String HttpLibrarySources_Username;
	public static String HttpLibrarySources_Password;

	private static final String BUNDLE_NAME = "plugin"; //$NON-NLS-1$

	public static String DirsWithArchives;
	public static String DirsWithUnzippedTypeLibs;

	public static String ExtractedLibraryImportWizard;

	public static String ImportExtractedFiles;

	public static String LibraryPage_Comment;
	public static String LibraryPage_Name;
	public static String LibraryPage_SymbolicName;
	public static String LibraryPage_Version;
	public static String LibraryPage_Sorting;
	public static String LibraryPage_Path;
	public static String LibraryPage_Columns;

	public static String LibrarySourceBuilder_gitlab_package_version;

	public static String LibrarySourceBuilder_project;

	public static String LibrarySourceBuilder_pkg;

	public static String LibrarySourceBuilder_v;

	public static String LibrarySourceBuilder_gitlab_project;

	public static String LibrarySourceBuilder_comment;

	public static String LibrarySourceBuilder_dir;

	public static String LibrarySourceBuilder_file;

	public static String LibrarySourceBuilder_file_system;

	public static String LibrarySourceBuilder_gitlab_package;

	public static String LibrarySourceBuilder_lib;

	public static String LibrarySourceBuilder_name;

	public static String LibrarySourceBuilder_path;

	public static String LibrarySourceBuilder_sym_name;

	public static String LibrarySourceBuilder_uri;

	public static String LibrarySourceBuilder_version;

	public static String PreferenceForceLoad;
	public static String PreferenceLoadingGroup;

	public static String UnifiedLibraryImportWizardPage_Available_Libraries;

	public static String UnifiedLibraryImportWizardPage_brows;

	public static String UnifiedLibraryImportWizardPage_config;

	public static String UnifiedLibraryImportWizardPage_failed;

	public static String UnifiedLibraryImportWizardPage_feiled_load;

	public static String UnifiedLibraryImportWizardPage_hide_non_valid;

	public static String UnifiedLibraryImportWizardPage_ImportIntoProject;

	public static String UnifiedLibraryImportWizardPage_LibraryImport;

	public static String UnifiedLibraryImportWizardPage_loading;

	public static String UnifiedLibraryImportWizardPage_loading_from;

	public static String UnifiedLibraryImportWizardPage_manage;

	public static String UnifiedLibraryImportWizardPage_no_lib;

	public static String UnifiedLibraryImportWizardPage_no_lib_Available;

	public static String UnifiedLibraryImportWizardPage_no_lib_src;

	public static String UnifiedLibraryImportWizardPage_no_src;

	public static String UnifiedLibraryImportWizardPage_no_project;

	public static String UnifiedLibraryImportWizardPage_op_cancled;

	public static String UnifiedLibraryImportWizardPage_refresh;

	public static String UnifiedLibraryImportWizardPage_sel_lib;

	public static String UnifiedLibraryImportWizardPage_select_to_see_details;

	public static String UnifiedLibraryImportWizardPage_show_latest;

	public static String UnifiedLibraryImportWizardPage_source;

	public static String UnifiedLibraryImportWizardPage_work_with;

	public static String LibraryExporter_Title;
	public static String LibraryExporter_CollectingTypes;
	public static String LibraryExporter_Description;
	public static String LibraryExporter_Preview_Title;
	public static String LibraryExporter_Preview_Description;
	public static String LibraryExporter_OutputDirectory;
	public static String LibraryExporter_Browse;
	public static String LibraryExporter_BrowseText;
	public static String LibraryExporter_BrowseMessage;
	public static String LibraryExporter_ErrorTitle;
	public static String LibraryExporter_ErrorMessage;
	public static String LibraryExporter_IncludedTypes;
	public static String LibraryExporter_UnusedTypes;
	public static String LibraryExporter_PackageName;
	public static String LibraryExporter_TypeName;
	public static String LibraryExporter_TypeSelection;
	public static String LibraryExporter_UseIncludeExclude;
	public static String LibraryExporter_ExportAllTypes;
	public static String LibraryExporter_ExportTypesAsSIFB;

	// Manage Library Wizard
	public static String ManageLibraryWizard_Label;
	public static String ManageLibraryWizard_Description;

	public static String ManageLibraryWizard_CurrentVersion;
	public static String ManageLibraryWizard_Change;
	public static String ManageLibraryWizard_LoadRemoteVersions;
	public static String ManageLibraryWizard_SymbolicName;
	public static String ManageLibraryWizard_PlannigPage_Titel;
	public static String ManageLibraryWizard_PreviewPage_Titel;
	public static String ManageLibraryWizard_PreviewPage_Description;

	// Manifest Editor
	public static String ManifestEditor_AddLibrary;
	public static String ManifestEditor_Attributes;
	public static String ManifestEditor_AttributeName;
	public static String ManifestEditor_AttributeType;
	public static String ManifestEditor_AttributeValue;
	public static String ManifestEditor_AttributeComment;
	public static String ManifestEditor_AttributeAdd;
	public static String ManifestEditor_AttributeRemove;

	public static String ManifestEditor_Author;
	public static String ManifestEditor_Comment;
	public static String ManifestEditor_Contents;
	public static String ManifestEditor_ConfigureVersionRange;
	public static String ManifestEditor_Date;
	public static String ManifestEditor_Dependencies;
	public static String ManifestEditor_DependencyName;
	public static String ManifestEditor_DependencyAdd;
	public static String ManifestEditor_DependencyRemove;
	public static String ManifestEditor_DependencyVersion;
	public static String ManifestEditor_Details;
	public static String ManifestEditor_ExcludePattern;
	public static String ManifestEditor_ExcludePatternAdd;
	public static String ManifestEditor_ExcludePatternRemove;
	public static String ManifestEditor_Export;
	public static String ManifestEditor_ImportLibraries;
	public static String ManifestEditor_IncludePattern;
	public static String ManifestEditor_IncludePatternAdd;
	public static String ManifestEditor_IncludePatternRemove;
	public static String ManifestEditor_InvalidVersion;
	public static String ManifestEditor_LatestInRange;
	public static String ManifestEditor_Latest;
	public static String ManifestEditor_Library;
	public static String ManifestEditor_LibraryName;
	public static String ManifestEditor_LibrarySymbolicName;
	public static String ManifestEditor_Libraries;
	public static String ManifestEditor_Name;
	public static String ManifestEditor_OpenError;
	public static String ManifestEditor_Product;
	public static String ManifestEditor_ProductInformation;
	public static String ManifestEditor_RefreshLibraries;
	public static String ManifestEditor_RemoveLibrary;
	public static String ManifestEditor_KeepEditing;
	public static String ManifestEditor_Replace;
	public static String ManifestEditor_ReplaceMessage;
	public static String ManifestEditor_ReplaceTitle;
	public static String ManifestEditor_SaveError;
	public static String ManifestEditor_SaveErrorTitle;
	public static String ManifestEditor_RequiredDependencies;
	public static String ManifestEditor_SetPattern;
	public static String ManifestEditor_SymbolicName;
	public static String ManifestEditor_TableAdd;
	public static String ManifestEditor_TableRemove;
	public static String ManifestEditor_Type;
	public static String ManifestEditor_Used;
	public static String ManifestEditor_Value;
	public static String ManifestEditor_Version;
	public static String ManifestEditor_VersionInformation;
	public static String ManifestEditor_VersionRange;

	public static String ManifestEditor_VersionRange_Description;
	public static String ManifestEditor_VersionRange_IncludeInRange;
	public static String ManifestEditor_VersionRange_Min;
	public static String ManifestEditor_VersionRange_Max;

	static {
		// initialize resource bundle
		NLS.initializeMessages(BUNDLE_NAME, Messages.class);
	}

	private Messages() {
		// empty private constructor
	}
}
