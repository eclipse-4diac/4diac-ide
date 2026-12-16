/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Anthropic Claude and
 * Cursor. The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Moritz Pflaum - initial API and implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.ethercat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URL;
import java.util.List;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.Path;
import org.eclipse.fordiac.ide.ethercat.EsiFileParser;
import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;

class EsiDeviceNamesTest {

	private static EsiFileParser parser;
	private static List<Device> devices;

	@BeforeAll
	static void parse() throws Exception {
		final Bundle bundle = FrameworkUtil.getBundle(EsiDeviceNamesTest.class);
		final URL url = FileLocator.find(bundle, new Path("data/esi/device-names.xml"), null); //$NON-NLS-1$
		if (url == null) {
			throw new IOException("Missing test fixture: data/esi/device-names.xml"); //$NON-NLS-1$
		}
		try (InputStream in = url.openStream()) {
			parser = new EsiFileParser(in);
			devices = parser.parseDevices();
		}
	}

	@Test
	void emptyTypeTextUsesEnglishName() {
		final Device device = devices.get(0);
		assertEquals("Coupler_without_type_text", device.deviceType); //$NON-NLS-1$
		assertEquals("Coupler without type text", device.comment); //$NON-NLS-1$
	}

	@Test
	void directCommentChildIsTheDeviceComment() {
		assertEquals("Device comment", devices.get(1).comment); //$NON-NLS-1$
	}

	@Test
	void doubleHexPrefixIsReadAsHexAndInvalidIndexIsReported() {
		assertEquals(new BigInteger("6041", 16), EsiFileParser.parseNumber("#x0x6041")); //$NON-NLS-1$ //$NON-NLS-2$
		final Device device = devices.get(2);
		assertEquals(1, device.txPdoes.size());
		assertEquals(1, device.txPdoes.getFirst().pdoEntries.size());
		assertEquals("statusword", device.txPdoes.getFirst().pdoEntries.getFirst().name); //$NON-NLS-1$
		assertEquals(1, parser.getWarnings().size());
		assertTrue(parser.getWarnings().getFirst().contains("#xZZ")); //$NON-NLS-1$
	}
}
