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
package org.eclipse.fordiac.ide.test.export;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.model.data.DataFactory;
import org.eclipse.fordiac.ide.model.data.DataType;
import org.eclipse.fordiac.ide.model.data.StructuredType;
import org.eclipse.fordiac.ide.model.datatype.helper.IecTypes.ElementaryTypes;
import org.eclipse.fordiac.ide.model.libraryElement.FBType;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.model.resource.FordiacTypeResourceFactory;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryTags;
import org.eclipse.fordiac.ide.test.model.typelibrary.DataTypeEntryMock;
import org.junit.jupiter.api.Test;

/**
 * Verifies that a struct literal used as initial value of a struct member is
 * exported, even if the type of the member is another copy of the type than
 * the one the literal is resolved against.
 */
@SuppressWarnings("nls")
class StructInitializerExportTest extends ExporterTestBase<FBType> {

	private static final String INNER_STRUCT_NAME = "StructInitInner";
	private static final String OUTER_STRUCT_NAME = "StructInitOuter";

	private StructuredType outerStruct;

	@Override
	void setupFunctionBlock() {
		final IProject project = ResourcesPlugin.getWorkspace().getRoot().getProject("test");
		final TypeLibrary typeLib = TypeLibraryManager.INSTANCE.getTypeLibrary(project);

		final StructuredType innerStruct = DataFactory.eINSTANCE.createStructuredType();
		innerStruct.setName(INNER_STRUCT_NAME);
		innerStruct.getMemberVariables().add(createStructMember("Duration", ElementaryTypes.REAL, "11.0"));
		innerStruct.getMemberVariables().add(createStructMember("Count", ElementaryTypes.INT, "3"));
		final DataTypeEntryMock innerEntry = new DataTypeEntryMock(innerStruct, typeLib,
				project.getFile(INNER_STRUCT_NAME + TypeLibraryTags.DATA_TYPE_FILE_ENDING_WITH_DOT));
		typeLib.addTypeEntry(innerEntry);
		FordiacTypeResourceFactory.INSTANCE.createResource(innerEntry.getURI()).getContents().add(innerStruct);

		outerStruct = DataFactory.eINSTANCE.createStructuredType();
		outerStruct.setName(OUTER_STRUCT_NAME);
		outerStruct.getMemberVariables().add(createStructMember("Step", innerStruct, "(Duration := 22.0)"));
		final DataTypeEntryMock outerEntry = new DataTypeEntryMock(outerStruct, typeLib,
				project.getFile(OUTER_STRUCT_NAME + TypeLibraryTags.DATA_TYPE_FILE_ENDING_WITH_DOT));
		typeLib.addTypeEntry(outerEntry);
		FordiacTypeResourceFactory.INSTANCE.createResource(outerEntry.getURI()).getContents().add(outerStruct);

		// the type library provides another copy of the inner struct
		final StructuredType innerStructCopy = EcoreUtil.copy(innerStruct);
		innerStructCopy.setTypeEntry(innerEntry);
		innerEntry.setType(innerStructCopy);
		FordiacTypeResourceFactory.INSTANCE.createResource(innerEntry.getURI()).getContents().add(innerStructCopy);
	}

	@Test
	void structInitializerIsExported() {
		final FileObject implFile = generateFunctionBlock(outerStruct).stream()
				.filter(f -> f.getName().endsWith(".cpp")).findFirst()
				.orElseThrow(() -> new AssertionError("No .cpp file was generated"));
		assertNoErrors(implFile.getErrors());
		final String content = implFile.getData().toString();
		final String expected = "var_Step(forte::CIEC_StructInitInner(22.0_REAL, 3_INT))";
		assertTrue(content.contains(expected), () -> "Expected to find \"" + expected + "\" in:\n" + content);
	}

	private static VarDeclaration createStructMember(final String name, final DataType type, final String value) {
		final VarDeclaration member = LibraryElementFactory.eINSTANCE.createVarDeclaration();
		member.setName(name);
		member.setType(type);
		member.setValueString(value);
		return member;
	}
}
