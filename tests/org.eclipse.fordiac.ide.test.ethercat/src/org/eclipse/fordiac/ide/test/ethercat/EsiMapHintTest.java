/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Cursor Composer.
 * The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Tim Grocki - initial API and implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.ethercat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.Path;
import org.eclipse.fordiac.ide.ethercat.EsiFileParser;
import org.eclipse.fordiac.ide.ethercat.EsiFileParser.EsiParseException;
import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.eclipse.fordiac.ide.ethercat.model.PdoEntry;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;

class EsiMapHintTest {

	@Test
	void appendsModularIoHintsForWidthAliases() throws Exception {
		final Device device = parseSingleDevice("data/esi/device-map-hints.xml"); //$NON-NLS-1$
		assertEquals(1, device.txPdoes.size());
		assertEquals(1, device.rxPdoes.size());

		final Map<String, PdoEntry> inputs = byName(device.txPdoes.getFirst().pdoEntries);
		assertTrue(inputs.get("BoolIn").comment.endsWith(", map to an IX")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(inputs.get("ByteIn").comment.endsWith(", map to an IB")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(inputs.get("Uint8In").comment.endsWith(", map to an IB")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(inputs.get("BitArr8In").comment.endsWith(", map to an IB")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(inputs.get("WordIn").comment.endsWith(", map to an IW")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(inputs.get("Uint16In").comment.endsWith(", map to an IW")); //$NON-NLS-1$ //$NON-NLS-2$

		final Map<String, PdoEntry> outputs = byName(device.rxPdoes.getFirst().pdoEntries);
		assertTrue(outputs.get("ByteOut").comment.endsWith(", map to a QB")); //$NON-NLS-1$ //$NON-NLS-2$
		assertTrue(outputs.get("WordOut").comment.endsWith(", map to a QW")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Test
	void marksUnknownTypesUnsupportedAndDefersBitAndReal() throws Exception {
		final Device device = parseSingleDevice("data/esi/device-map-hints.xml"); //$NON-NLS-1$
		final Map<String, PdoEntry> inputs = byName(device.txPdoes.getFirst().pdoEntries);

		assertTrue(inputs.get("Int24In").comment.endsWith(", unsupported")); //$NON-NLS-1$ //$NON-NLS-2$
		assertFalse(inputs.get("Bit2In").comment.contains("map to")); //$NON-NLS-1$ //$NON-NLS-2$
		assertFalse(inputs.get("Bit2In").comment.contains("unsupported")); //$NON-NLS-1$ //$NON-NLS-2$
		assertFalse(inputs.get("RealIn").comment.contains("map to")); //$NON-NLS-1$ //$NON-NLS-2$
		assertFalse(inputs.get("RealIn").comment.contains("unsupported")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static Map<String, PdoEntry> byName(final List<PdoEntry> entries) {
		return entries.stream().collect(Collectors.toMap(entry -> entry.name, Function.identity()));
	}

	private static Device parseSingleDevice(final String bundlePath) throws EsiParseException, IOException {
		try (InputStream in = openFixture(bundlePath)) {
			final List<Device> devices = new EsiFileParser(in).parseDevices();
			assertEquals(1, devices.size());
			return devices.getFirst();
		}
	}

	private static InputStream openFixture(final String bundlePath) throws IOException {
		final Bundle bundle = FrameworkUtil.getBundle(EsiMapHintTest.class);
		final URL url = FileLocator.find(bundle, new Path(bundlePath), null);
		if (url == null) {
			throw new IOException("Missing test fixture: " + bundlePath); //$NON-NLS-1$
		}
		return url.openStream();
	}
}
