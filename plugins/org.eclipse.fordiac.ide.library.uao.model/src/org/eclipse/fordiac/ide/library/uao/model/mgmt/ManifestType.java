/**
 * *******************************************************************************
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
 * *******************************************************************************
 */
package org.eclipse.fordiac.ide.library.uao.model.mgmt;

import org.eclipse.emf.ecore.EObject;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Manifest Type</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link org.eclipse.fordiac.ide.library.uao.model.mgmt.ManifestType#getLibrary <em>Library</em>}</li>
 *   <li>{@link org.eclipse.fordiac.ide.library.uao.model.mgmt.ManifestType#getDependencies <em>Dependencies</em>}</li>
 * </ul>
 *
 * @see org.eclipse.fordiac.ide.library.uao.model.mgmt.MgmtPackage#getManifestType()
 * @model extendedMetaData="name='Manifest_._type' kind='elementOnly'"
 * @generated
 */
public interface ManifestType extends EObject {
	/**
	 * Returns the value of the '<em><b>Library</b></em>' containment reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Library</em>' containment reference.
	 * @see #setLibrary(LibraryType)
	 * @see org.eclipse.fordiac.ide.library.uao.model.mgmt.MgmtPackage#getManifestType_Library()
	 * @model containment="true" required="true"
	 *        extendedMetaData="kind='element' name='Library' namespace='##targetNamespace'"
	 * @generated
	 */
	LibraryType getLibrary();

	/**
	 * Sets the value of the '{@link org.eclipse.fordiac.ide.library.uao.model.mgmt.ManifestType#getLibrary <em>Library</em>}' containment reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Library</em>' containment reference.
	 * @see #getLibrary()
	 * @generated
	 */
	void setLibrary(LibraryType value);

	/**
	 * Returns the value of the '<em><b>Dependencies</b></em>' containment reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Dependencies</em>' containment reference.
	 * @see #setDependencies(DependenciesType)
	 * @see org.eclipse.fordiac.ide.library.uao.model.mgmt.MgmtPackage#getManifestType_Dependencies()
	 * @model containment="true" required="true"
	 *        extendedMetaData="kind='element' name='Dependencies' namespace='##targetNamespace'"
	 * @generated
	 */
	DependenciesType getDependencies();

	/**
	 * Sets the value of the '{@link org.eclipse.fordiac.ide.library.uao.model.mgmt.ManifestType#getDependencies <em>Dependencies</em>}' containment reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Dependencies</em>' containment reference.
	 * @see #getDependencies()
	 * @generated
	 */
	void setDependencies(DependenciesType value);

} // ManifestType
