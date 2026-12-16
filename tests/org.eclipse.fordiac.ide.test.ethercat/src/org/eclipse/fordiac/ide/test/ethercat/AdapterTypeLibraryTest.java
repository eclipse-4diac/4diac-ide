/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Anthropic Claude.
 * The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Tim Grocki - initial API and implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.ethercat;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("nls")
class AdapterTypeLibraryTest {

	/** io library of this repository, seen from the test project. */
	private static final Path ETHERCAT_TYPELIB = Path.of("../../data/typelibrary/io-3.0.0/typelib/ethercat");

	@ParameterizedTest
	@ValueSource(strings = { Device.ETH_ADAPTER_TYPE, Device.EBUS_ADAPTER_TYPE, Device.SLOT_ADAPTER_TYPE })
	void adapterTypeIsInTheIoLibrary(final String adapterType) {
		final String name = adapterType.substring(adapterType.lastIndexOf(':') + 1);
		final Path file = ETHERCAT_TYPELIB.resolve(name + ".adp");
		assertTrue(Files.isRegularFile(file), () -> "missing " + file.toAbsolutePath().normalize());
	}
}
