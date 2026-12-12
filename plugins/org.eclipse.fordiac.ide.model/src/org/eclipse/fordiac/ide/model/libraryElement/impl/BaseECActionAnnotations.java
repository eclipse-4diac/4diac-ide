/*******************************************************************************
 * Copyright (c) 2026 Martin Erich Jobst
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Martin Jobst - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.model.libraryElement.impl;

import java.text.MessageFormat;
import java.util.Map;

import org.eclipse.emf.common.util.BasicDiagnostic;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.fordiac.ide.model.Messages;
import org.eclipse.fordiac.ide.model.errormarker.FordiacMarkerHelper;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterFB;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECState;
import org.eclipse.fordiac.ide.model.libraryElement.BaseFBType;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.InterfaceList;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.libraryElement.util.LibraryElementValidator;

public final class BaseECActionAnnotations {

	static Event getOutput(final BaseECAction action) {
		final String outputName = action.getOutputName();
		if (outputName == null) {
			return null;
		}
		final BaseECState<?> ecState = action.getECState();
		if (ecState == null) {
			return null;
		}
		final BaseFBType baseFBType = ecState.getBaseFBType();
		if (baseFBType == null) {
			return null;
		}
		final InterfaceList interfaceList = baseFBType.getInterfaceList();
		if (interfaceList == null) {
			return null;
		}

		final int separator = outputName.indexOf('.');
		if (separator < 0) {
			return interfaceList.getEventOutputs().stream()
					.filter(event -> event.getName().equalsIgnoreCase(outputName)).findFirst().orElse(null);
		}

		final AdapterDeclaration adapter = interfaceList.getAdapter(outputName.substring(0, separator));
		if (adapter == null) {
			return null;
		}
		final AdapterFB adapterFB = adapter.getAdapterFB();
		if (adapterFB == null) {
			return null;
		}
		final String eventName = outputName.substring(separator + 1);
		return adapterFB.getInterface().getEventInputs().stream()
				.filter(event -> event.getName().equalsIgnoreCase(eventName)).findFirst().orElse(null);
	}

	static void setOutput(final BaseECAction action, final Event event) {
		if (event == null) {
			action.setOutputName(null);
		} else if (event.getBlockFBNetworkElement() instanceof final AdapterFB adapterFB) {
			action.setOutputName(adapterFB.getName() + "." + event.getName()); //$NON-NLS-1$
		} else {
			action.setOutputName(event.getName());
		}
	}

	public static boolean validateOutputEvent(final BaseECAction action, final DiagnosticChain diagnostics,
			final Map<Object, Object> context) {
		if (action.getOutputName() != null && !action.getOutputName().isBlank() && action.getOutput() == null) {
			if (diagnostics != null) {
				diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, LibraryElementValidator.DIAGNOSTIC_SOURCE,
						LibraryElementValidator.BASE_EC_ACTION__VALIDATE_OUTPUT_EVENT,
						MessageFormat.format(Messages.BaseECActionAnnotations_MissingOutputEvent,
								action.getOutputName()),
						FordiacMarkerHelper.getDiagnosticData(action,
								LibraryElementPackage.Literals.BASE_EC_ACTION__OUTPUT_NAME)));
			}
			return false;
		}
		return true;
	}

	private BaseECActionAnnotations() {
		throw new UnsupportedOperationException();
	}
}
