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
package org.eclipse.fordiac.ide.typemanagement.tests;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.eclipse.fordiac.ide.typemanagement.tests.StructRenameTestFixture.PROJECT_NAME;
import static org.eclipse.fordiac.ide.typemanagement.tests.StructRenameTestFixture.PROJECT_PATH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.eclipse.fordiac.ide.model.typelibrary.DocumentationAssetHelper;
import org.eclipse.fordiac.ide.systemmanagement.SystemManager;
import org.eclipse.ltk.core.refactoring.RefactoringStatus;
import org.eclipse.ltk.core.refactoring.resource.DeleteResourcesDescriptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DocumentationAssetRefactoringTest {

	private static final String DOCUMENT = "type.adoc"; //$NON-NLS-1$
	private static final String CONTENT = "= Producer"; //$NON-NLS-1$
	private static final String NEW_NAME = "NewProducer.fbt"; //$NON-NLS-1$

	private IProject project;
	private IFile type;
	private IFolder assets;

	@BeforeEach
	void setUp() throws Exception {
		SystemManager.INSTANCE.name();
		RefactoringTestSupport.flushUndoHistory();
		project = RefactoringTestSupport.importProjectIntoWorkspace(PROJECT_NAME, PROJECT_PATH);
		type = project.getFile("Type Library/StructProducer.fbt"); //$NON-NLS-1$
		assets = DocumentationAssetHelper.getDocumentationAssetFolder(type);
		assets.create(false, true, null);
		assets.getFile(DOCUMENT).create(new ByteArrayInputStream(CONTENT.getBytes(UTF_8)), false, null);
	}

	@AfterEach
	void tearDown() throws Exception {
		RefactoringTestSupport.deleteProject(project);
	}

	@Test
	void renameDocumentationWithType() throws Exception {
		RefactoringTestSupport.performRename(type, NEW_NAME);
		final IFolder renamed = project.getFolder("Type Library/.NewProducer.fbt.assets"); //$NON-NLS-1$
		verifyMoveAndUndo(renamed);
	}

	@Test
	void keepExistingDestinationOnRename() throws Exception {
		final IFolder occupied = project.getFolder("Type Library/.NewProducer.fbt.assets"); //$NON-NLS-1$
		occupied.create(false, true, null);
		assertTrue(RefactoringTestSupport.checkRenameConditions(type, NEW_NAME).hasFatalError());
		assertTrue(type.exists());
		assertDocument(assets);
	}

	@Test
	void rejectDestinationFileWithDifferentCaseOnCaseInsensitiveFileSystems() throws Exception {
		final IFile occupied = project.getFile("Type Library/.NewProducer.FBT.assets"); //$NON-NLS-1$
		occupied.create(new ByteArrayInputStream(CONTENT.getBytes(UTF_8)), false, null);
		final boolean sameFile = project.getFile("Type Library/.NewProducer.fbt.assets").getLocation().toFile().exists(); //$NON-NLS-1$
		assertEquals(sameFile, RefactoringTestSupport.checkRenameConditions(type, NEW_NAME).hasFatalError());
		assertTrue(type.exists());
		assertTrue(occupied.exists());
		assertDocument(assets);
	}

	@Test
	void moveDocumentationWithType() throws Exception {
		final IFolder destination = project.getFolder("Type Library/mypackage"); //$NON-NLS-1$
		RefactoringTestSupport.performMove(type, destination);
		verifyMoveAndUndo(destination.getFolder(assets.getName()));
	}

	@Test
	void moveLegacyFolderOnlyWhenItBelongsToType() throws Exception {
		final IFolder otherCase = project.getFolder("Type Library/.StructProducer.FBT.assets"); //$NON-NLS-1$
		assets.delete(false, null);
		otherCase.create(false, true, null);
		otherCase.getFile(DOCUMENT).create(new ByteArrayInputStream(CONTENT.getBytes(UTF_8)), false, null);
		final boolean sameFolder = assets.getLocation().toFile().exists();
		final IFolder destination = project.getFolder("Type Library/mypackage"); //$NON-NLS-1$
		RefactoringTestSupport.performMove(type, destination);
		final IFolder moved = destination.getFolder(assets.getName());
		assertTrue(destination.getFile(type.getName()).exists());
		assertEquals(sameFolder, moved.exists());
		assertEquals(!sameFolder, otherCase.exists());
		assertDocument(sameFolder ? moved : otherCase);
		RefactoringTestSupport.undoLastRefactoring();
		assertDocument(otherCase);
	}

	@Test
	void leaveBothFoldersIntactOnMoveConflict() throws Exception {
		final IFolder destination = project.getFolder("Type Library/mypackage"); //$NON-NLS-1$
		final IFolder occupied = destination.getFolder(assets.getName());
		occupied.create(false, true, null);
		RefactoringTestSupport.performMove(type, destination);
		assertTrue(type.exists());
		assertDocument(assets);
		assertTrue(occupied.exists());
		assertFalse(occupied.getFile(DOCUMENT).exists());
	}

	@Test
	void deleteTypeAndExplicitlySelectedDocumentation() throws Exception {
		final DeleteResourcesDescriptor descriptor = new DeleteResourcesDescriptor();
		descriptor.setResourcePaths(new IPath[] { type.getFullPath(), assets.getFullPath() });
		RefactoringTestSupport.performRefactoring(descriptor.createRefactoring(new RefactoringStatus()));
		assertFalse(assets.exists());
		assertFalse(type.exists());
		RefactoringTestSupport.undoLastRefactoring();
		assertTrue(type.exists());
		assertDocument(assets);
	}

	@Test
	void deleteDocumentationWithType() throws Exception {
		RefactoringTestSupport.performDelete(type);
		assertFalse(assets.exists());
		RefactoringTestSupport.undoLastRefactoring();
		assertDocument(assets);
		RefactoringTestSupport.redoLastRefactoring();
		assertFalse(assets.exists());
	}

	private void verifyMoveAndUndo(final IFolder target) throws Exception {
		assertFalse(assets.exists());
		assertDocument(target);
		RefactoringTestSupport.undoLastRefactoring();
		assertFalse(target.exists());
		assertDocument(assets);
		RefactoringTestSupport.redoLastRefactoring();
		assertFalse(assets.exists());
		assertDocument(target);
	}

	private static void assertDocument(final IFolder folder) throws Exception {
		try (var contents = folder.getFile(DOCUMENT).getContents()) {
			assertEquals(CONTENT, new String(contents.readAllBytes(), UTF_8));
		}
	}
}
