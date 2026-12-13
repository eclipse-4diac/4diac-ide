/*******************************************************************************
 * Copyright (c) 2017, 2024 fortiss GmbH, Andrea Zoitl, Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Alois Zoitl
 *     - initial API and implementation and/or initial documentation
 *   Andrea Zoitl
 *     - Externalized all translatable strings
 *   Martin Jobst
 *     - add strings for Build Path property page
 *   Michael Oberlehner - add struct member refactoring
 *******************************************************************************/

package org.eclipse.fordiac.ide.typemanagement;

import org.eclipse.osgi.util.NLS;

@SuppressWarnings("squid:S3008") // tell sonar the java naming convention does not make sense for this class
public final class Messages extends NLS {
	private static final String BUNDLE_NAME = "plugin"; //$NON-NLS-1$

	public static String AbstractCommandChange_CannotExecuteCommand;

	public static String AbstractCommandChange_NoSuchElement;
	public static String AddStructMemberRefactoring_AddMemberChange;
	public static String AddStructMemberRefactoring_CannotConnect;
	public static String AddStructMemberRefactoring_ChangeName;
	public static String AddStructMemberRefactoring_DuplicateName;
	public static String AddStructMemberRefactoring_GenericType;
	public static String AddStructMemberRefactoring_IncompatibleType;
	public static String AddStructMemberRefactoring_InvalidContext;
	public static String AddStructMemberRefactoring_InvalidName;
	public static String AddStructMemberRefactoring_InvalidPosition;
	public static String AddStructMemberRefactoring_MissingType;
	public static String AddStructMemberRefactoring_ModelChanged;
	public static String AddStructMemberRefactoring_MultipleUsesWarning;
	public static String AddStructMemberRefactoring_Name;
	public static String AddStructMemberRefactoring_RecursiveType;
	public static String AddStructMemberRefactoring_StructReadOnly;
	public static String AddStructMemberRefactoring_TargetReadOnly;
	public static String AddStructMemberRefactoring_UIError;
	public static String AddStructMemberWizardPage_Append;
	public static String AddStructMemberWizardPage_Before;
	public static String AddStructMemberWizardPage_Comment;
	public static String AddStructMemberWizardPage_Description;
	public static String AddStructMemberWizardPage_Name;
	public static String AddStructMemberWizardPage_Position;
	public static String AddStructMemberWizardPage_SelectType;
	public static String AddStructMemberWizardPage_SelectTypeMessage;
	public static String AddStructMemberWizardPage_SelectTypeTitle;
	public static String AddStructMemberWizardPage_Title;
	public static String AddStructMemberWizardPage_Type;

	public static String AttributeValueChange_AttributeValueChanged;

	public static String BuildPathPropertyPage_AddExclude;

	public static String BuildPathPropertyPage_AddExcludePattern;

	public static String BuildPathPropertyPage_AddFolder;

	public static String BuildPathPropertyPage_AddInclude;

	public static String BuildPathPropertyPage_AddIncludePattern;

	public static String BuildPathPropertyPage_AddSourceFolder;

	public static String BuildPathPropertyPage_Edit;

	public static String BuildPathPropertyPage_EditAttribute;

	public static String BuildPathPropertyPage_EditPattern;

	public static String BuildPathPropertyPage_EditSourceFolder;

	public static String BuildPathPropertyPage_EmptyPatternError;

	public static String BuildPathPropertyPage_EnterNewPattern;

	public static String BuildPathPropertyPage_EnterNewValue;

	public static String BuildPathPropertyPage_Remove;

	public static String BuildPathPropertyPage_SaveError;

	public static String BuildPathPropertyPage_Toggle;

	public static String CommandRedoChange_CannotRedoCommand;

	public static String CommandUndoChange_CannotUndoCommand;
	public static String ChangePackageNameRefactoring_Name;
	public static String ChangePackageNameRefactoring_NoTypeEntry;
	public static String ChangePackageNameRefactoring_ProblemOccurred;
	public static String ChangePackageNameRefactoring_QuickFixTooltip;
	public static String ChangePackageNameRefactoring_Tooltip;
	public static String ChangePackageNameRefactoringProcessor_Name;
	public static String ChangePackageNameRefactoringWizardPage_Name;
	public static String ConditionExpressionEdit_ConditionExpressionChanged;
	public static String ConnectionsToStructRefactoring_ChangeName;
	public static String ConnectionsToStructRefactoring_CheckPreconditions;
	public static String ConnectionsToStructRefactoring_IncompatibleStructType;
	public static String ConnectionsToStructRefactoring_InvalidName;
	public static String ConnectionsToStructRefactoring_InvalidType;
	public static String ConnectionsToStructRefactoring_NameExists;
	public static String ConnectionsToStructRefactoring_ProgressText;
	public static String ConnectionsToStructRefactoring_RefactoringTitle;
	public static String ConnectionsToStructRefactoring_SameFBSameName;
	public static String ConnectionsToStructRefactoring_SelectionIsNoStruct;
	public static String ConnectionsToStructRefactoring_EventConflict;
	public static String ConnectionsToStructRefactoring_IsServiceFB;
	public static String ConnectionsToStructRefactoring_NoFB;
	public static String ConnectionsToStructRefactoring_PortsNoMatch;
	public static String ConnectionsToStructRefactoring_StructExists;
	public static String ConnectionsToStructRefactoring_Source;
	public static String ConnectionsToStructRefactoring_Destination;
	public static String ConnectionsToStructRefactoring_Output;
	public static String ConnectionsToStructRefactoring_Input;
	public static String ConnectionsToStructRefactoring_MissingStructManipulator;

	public static String ConnectionsToStructWizard_PageTitle;
	public static String ConnectionsToStructWizard_WindowTitle;
	public static String ConnectionsToStructWizardPage_AnyStruct;
	public static String ConnectionsToStructWizardPage_Description;
	public static String ConnectionsToStructWizardPage_ExistingStruct;
	public static String ConnectionsToStructWizardPage_InName;
	public static String ConnectionsToStructWizardPage_InvalidStructName;
	public static String ConnectionsToStructWizardPage_Name;
	public static String ConnectionsToStructWizardPage_NewType;
	public static String ConnectionsToStructWizardPage_OutName;
	public static String ConnectionsToStructWizardPage_SolveConflicts;
	public static String ConnectionsToStructWizardPage_Title;

	public static String CreateStructChange_Name;
	public static String RepairBrokenConnectionChange_Name;
	public static String ReplaceVarsWithStructChange_Inputs;
	public static String ReplaceVarsWithStructChange_Outputs;
	public static String ReplaceVarsWithStructChange_Replace;
	public static String ReplaceVarsWithStructChange_Struct;
	public static String SystemConnectStructChange_Name;
	public static String SystemUpdateFBChange_Name;
	public static String ConnectionsToStructRefactoring_FBNotInSystem;
	public static String ReplaceVarsWithStructChange_NotContained;

	public static String DataTypeChange_TypeDeclarationChanged;
	public static String DataTypeChange_DataTypeChanged;

	public static String DeleteFBTypeParticipant_Name;
	public static String DocumentationAssets_InvalidDestination;
	public static String DeleteFBTypeParticipant_TypeInUseWarning;
	public static String DeleteFBTypeParticipant_Change_DeleteFBTypeInterface;
	public static String DeleteFBTypeParticipant_Change_UpdateMemberVariable;
	public static String DeleteFBTypeParticipant_Change_UpdateAttribute;
	public static String DeleteFBTypeParticipant_Change_DeleteSubappPins;
	public static String DeleteFBTypeParticipant_Change_SafeDeletionChangeTitle;
	public static String DeleteFBTypeParticipant_Change_UpdateFBType;
	public static String DeleteFBTypeParticipant_Change_UpdateInstance;
	public static String DeleteFBTypeParticipant_Change_UpdateInternalFB;
	public static String DeleteFBTypeParticipant_Change_UpdateManipulator;
	public static String DeleteFBTypeParticipant_Change_UpdateSubappPins;
	public static String FBTypeComposedAdapterFactory_FBTypecomposedAdapterFactoryShouldNotBeInsantiated;
	public static String IFordiacPreviewChange_Reconnect0;

	public static String ImportChange_ImportedNamespaceChanged;

	public static String InitialValueChange_InitialValueChanged;

	public static String MoveTypeToPackage;
	public static String MoveTypeToPackage_UpdateDataTypeInstance;
	public static String MoveTypeToPackage_RenamePackageTo;
	public static String MoveTypeToPackage_PackageNameIsTheSame;
	public static String MoveTypeToPackage_UpdateInstances;
	public static String MoveTypeToPackage_NameChanged;
	public static String MoveTypeToPackage_UpdateTypeEntryFile;
	public static String FordiacCopyProcessor_Name;
	public static String FordiacCopyProcessor_CompositeChangeName;
	public static String CopyResourceChange_Name;
	public static String CopyTypeChange_CannotLoadResource;
	public static String CopyTypeChange_CannotSaveResource;
	public static String CopyTypeChange_RenamePackage;
	public static String Copy_RenameDialog_Message;
	public static String Copy_RenameDialog_MustBeNewName;
	public static String Copy_RenameDialog_NameAlreadyExists;
	public static String Copy_RenameDialog_Title;

	public static String Copy_OverwriteDialog_Title;
	public static String Copy_OverwriteDialog_Message;
	public static String Copy_OverwriteDialog_Source;
	public static String Copy_OverwriteDialog_Destination;

	public static String NewFBTypeWizard_TemplateNotAvailable;
	public static String NewFBTypeWizardPage_TypeAlreadyExists;
	public static String NewFBTypeWizardPage_FileAlreadyExists;
	public static String NewFBTypeWizardPage_CreateNewType;
	public static String NewFBTypeWizardPage_CreateNewTypeFromTemplateType;
	public static String NewFBTypeWizardPage_CouldNotFindTemplateFiles;
	public static String NewFBTypeWizardPage_EmptyTypenameIsNotValid;
	public static String NewFBTypeWizardPage_NewTypePage;
	public static String NewFBTypeWizardPage_NoTypeSelected;
	public static String NewFBTypeWizardPage_NoTypeTemplatesFoundCheckTemplatesDirectory;
	public static String NewFBTypeWizardPage_OpenTypeForEditingWhenDone;
	public static String NewFBTypeWizardPage_InvalidOrNoComment;
	public static String NewVersionOf;
	public static String RenameElementChange_InvalidName;

	public static String RenameElementChange_NameChanged;
	public static String RenameElementRefactoringParticipant_Name;
	public static String RenameElementRefactoringProcessor_Name;

	public static String RenameElementRefactoringProcessor_RenamePinInType;
	public static String RenameElementRefactoringProcessor_RenamePinInInstance;
	public static String RenameElementRefactoringWizardPage_Name;
	public static String RenameType_Name;
	public static String OpenTypeHandler_EDITOR_OPEN_ERROR_MESSAGE;
	public static String OpenTypeHandler_OPEN_TYPE_ERROR_TITLE;
	public static String OpenTypeHandler_OPEN_TYPE_TITLE;
	public static String OpenTypeHandler_DialogMessage;
	public static String OpenTypeHandler_SearchInAllProjects;

	public static String typeLibraryHasAlreadyBeenExtracted;
	public static String typeManagementPreferencePageTitle;
	public static String typeManagementPreferencePageIdentificationTitle;
	public static String typeManagementPreferencePageVersionTitle;
	public static String typeManagementPreferencePageDescription;

	public static String Refactoring_StructUsers;
	public static String Refactoring_RenameChangeName;
	public static String Refactoring_UpdateTypeEntryChange;

	public static String RefactoringUtil_SaveAllButton;

	public static String RefactoringUtil_SaveAllMessage;

	public static String RefactoringUtil_SaveAllTitle;

	public static String RepairBrokenConnectionWizardPage_Description;
	public static String RepairBrokenConnectionWizardPage_Dots;
	public static String RepairBrokenConnectionWizardPage_Name;
	public static String RepairBrokenConnectionWizardPage_Title;
	public static String RepairBrokenConnectionWizardPage_Type;

	public static String PreviewChange_DeleteChoice;
	public static String PreviewChange_ChangeToAnyStruct;
	public static String PreviewChange_ReplaceWithMarker;

	public static String SafeStructDeletionChange_RootNodeChangeText;

	public static String TypeFromTemplateCreator_TemplateErrors;

	public static String UpdateUntypedSubappPinChange_0;
	public static String UpdateFBInstances;

	static {
		// initialize resource bundle
		NLS.initializeMessages(BUNDLE_NAME, Messages.class);
	}

	private Messages() {
		// empty private constructor
	}
}
