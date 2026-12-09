/********************************************************************************
 * Copyright (c) 2026 ,Primetals Technologies Austria GmbH
 *
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *  Mario Kastner- initial API and implementation and/or initial documentation
 ********************************************************************************/
package org.eclipse.fordiac.ide.library.model;

import org.eclipse.osgi.util.NLS;

/** The Class Messages. */
@SuppressWarnings("squid:S3008") // tell sonar the java naming convention does not make sense for this class
public final class Messages extends NLS {
	private static final String BUNDLE_NAME = "plugin"; //$NON-NLS-1$

	public static String ManifestHelper_CannotCreateManifest;
	public static String Annotations_InvalidSymbolicName;
	public static String VersionValidaton_DeclarationError;
	public static String VersionValidation_MissingDeclaration;
	public static String VersionValidation_UnknownProduct;
	public static String ExportAnnotations_DuplicateLibrary;
	public static String DependenciesAnnotations_DuplicateSymName;
	public static String LibraryElementAnnotations_InvalidPattern;
	public static String VersionInfoAnnotations_InvalidDate;

	public static String SymbolicNameVerifier_EmptyName;
	public static String SymbolicNameVerifier_InvalidStart;
	public static String SymbolicNameVerifier_InvalidCharacter;

	static {
		// initialize resource bundle
		NLS.initializeMessages(BUNDLE_NAME, Messages.class);
	}

	private Messages() {
		// empty private constructor
	}
}
