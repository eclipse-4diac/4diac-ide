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

import org.eclipse.fordiac.ide.model.libraryElement.AdapterDeclaration;
import org.eclipse.fordiac.ide.model.libraryElement.AdapterFB;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECAction;
import org.eclipse.fordiac.ide.model.libraryElement.BaseECState;
import org.eclipse.fordiac.ide.model.libraryElement.BaseFBType;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.InterfaceList;

public final class BaseECActionAnnotations {

	static Event getOutputEvent(final BaseECAction action) {
		final String output = action.getOutput();
		if (output == null) {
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

		final int separator = output.indexOf('.');
		if (separator < 0) {
			return interfaceList.getEventOutputs().stream().filter(event -> event.getName().equalsIgnoreCase(output))
					.findFirst().orElse(null);
		}

		final AdapterDeclaration adapter = interfaceList.getAdapter(output.substring(0, separator));
		if (adapter == null) {
			return null;
		}
		final AdapterFB adapterFB = adapter.getAdapterFB();
		if (adapterFB == null) {
			return null;
		}
		final String eventName = output.substring(separator + 1);
		return adapterFB.getInterface().getEventInputs().stream()
				.filter(event -> event.getName().equalsIgnoreCase(eventName)).findFirst().orElse(null);
	}

	static void setOutputEvent(final BaseECAction action, final Event event) {
		if (event == null) {
			action.setOutput(null);
		} else if (event.getBlockFBNetworkElement() instanceof final AdapterFB adapterFB) {
			action.setOutput(adapterFB.getName() + "." + event.getName()); //$NON-NLS-1$
		} else {
			action.setOutput(event.getName());
		}
	}

	private BaseECActionAnnotations() {
		throw new UnsupportedOperationException();
	}
}
