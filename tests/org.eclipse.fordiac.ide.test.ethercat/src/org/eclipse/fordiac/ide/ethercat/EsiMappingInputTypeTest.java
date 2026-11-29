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
package org.eclipse.fordiac.ide.ethercat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.Path;
import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.eclipse.fordiac.ide.ethercat.model.Module;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Checks the data type of the mapping inputs in the generated device and module
 * types. 4diac FORTE reads these ids as STRING and rejects a WSTRING value on
 * them.
 *
 * This test calls the internal {@code EsiFileImporter.createFB}, which is
 * package-private only for this test, because the generated type has no other
 * seam short of running the import wizard. If a refactoring of the importer
 * breaks this test, change or replace it; it pins the generated pin type, not
 * the method.
 */
@SuppressWarnings("nls")
class EsiMappingInputTypeTest {

	@Test
	void deviceMappingInputsAreString() throws Exception {
		final List<Device> devices;
		try (InputStream in = openFixture("data/esi/device-mailbox-sm23.xml")) {
			devices = new EsiFileParser(in).parseDevices();
		}
		assertEquals(1, devices.size());

		final Document doc = new EsiFileImporter().createFB(devices.getFirst());

		assertEquals(Map.of("IN_1", "STRING", "OUT_1", "STRING"), mappingInputTypes(doc));
	}

	@Test
	void moduleMappingInputsAreString() throws Exception {
		final List<Module> modules;
		try (InputStream in = openFixture("data/esi/module-sm0.xml")) {
			modules = new EsiFileParser(in).parseModulesCatalog();
		}
		assertEquals(1, modules.size());

		final Document doc = new EsiFileImporter().createFB(modules.getFirst());

		assertEquals(Map.of("IN_1", "STRING", "OUT_1", "STRING"), mappingInputTypes(doc));
	}

	private static Map<String, String> mappingInputTypes(final Document doc) {
		final Map<String, String> types = new LinkedHashMap<>();
		final Element inputVars = (Element) doc.getElementsByTagName("InputVars").item(0);
		final NodeList declarations = inputVars.getElementsByTagName("VarDeclaration");
		for (int i = 0; i < declarations.getLength(); i++) {
			final Element declaration = (Element) declarations.item(i);
			final String name = declaration.getAttribute("Name");
			if (name.startsWith("IN_") || name.startsWith("OUT_")) {
				types.put(name, declaration.getAttribute("Type"));
			}
		}
		return types;
	}

	private static InputStream openFixture(final String bundlePath) throws IOException {
		final Bundle bundle = FrameworkUtil.getBundle(EsiMappingInputTypeTest.class);
		final URL url = FileLocator.find(bundle, new Path(bundlePath), null);
		if (url == null) {
			throw new IOException("Missing test fixture: " + bundlePath);
		}
		return url.openStream();
	}
}
