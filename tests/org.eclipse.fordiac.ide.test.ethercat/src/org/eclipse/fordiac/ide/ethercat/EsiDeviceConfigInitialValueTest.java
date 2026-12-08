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
 *   Andrii Kozhushko - check the generated Config initial value against ECDeviceConfig
 *******************************************************************************/
package org.eclipse.fordiac.ide.ethercat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The generated device types deploy the {@code Config} initial value, so every
 * member it names has to exist in the io library struct {@code ECDeviceConfig}.
 */
class EsiDeviceConfigInitialValueTest {

	private static final String DEVICE_CONFIG_TYPE = "data/typelibrary/io-3.0.0/typelib/ethercat/ECDeviceConfig.dtp"; //$NON-NLS-1$
	private static final Pattern MEMBER_NAME = Pattern.compile("(\\w+)\\s*:="); //$NON-NLS-1$

	@Test
	void configInitialValueNamesOnlyStructMembers() throws Exception {
		final Device device = parseSingleDevice("data/esi/device-sm0-inputs.xml"); //$NON-NLS-1$

		final Set<String> usedMembers = memberNames(EsiFileImporter.createDeviceConfigInitialValue(device));
		final Set<String> structMembers = structMembers(repositoryRoot().resolve(DEVICE_CONFIG_TYPE));

		assertTrue(usedMembers.contains("RevisionNo"), usedMembers::toString); //$NON-NLS-1$
		usedMembers.removeAll(structMembers);
		assertEquals(Set.of(), usedMembers, "members missing in ECDeviceConfig " + structMembers); //$NON-NLS-1$
	}

	private static Set<String> memberNames(final String initialValue) {
		final Set<String> result = new LinkedHashSet<>();
		final Matcher matcher = MEMBER_NAME.matcher(initialValue);
		while (matcher.find()) {
			result.add(matcher.group(1));
		}
		return result;
	}

	private static Set<String> structMembers(final Path dataTypeFile) throws Exception {
		final Set<String> result = new LinkedHashSet<>();
		try (InputStream in = Files.newInputStream(dataTypeFile)) {
			final NodeList members = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in)
					.getElementsByTagName("VarDeclaration"); //$NON-NLS-1$
			for (int i = 0; i < members.getLength(); i++) {
				result.add(((Element) members.item(i)).getAttribute("Name")); //$NON-NLS-1$
			}
		}
		return result;
	}

	private static Device parseSingleDevice(final String bundlePath) throws Exception {
		final Bundle bundle = FrameworkUtil.getBundle(EsiDeviceConfigInitialValueTest.class);
		final URL url = FileLocator.find(bundle, new org.eclipse.core.runtime.Path(bundlePath), null);
		if (url == null) {
			throw new IOException("Missing test fixture: " + bundlePath); //$NON-NLS-1$
		}
		final List<Device> devices;
		final String vendorId;
		try (InputStream in = url.openStream()) {
			final EsiFileParser parser = new EsiFileParser(in);
			vendorId = EsiFileParser.toUnsignedDecimal(parser.getVendorId());
			devices = parser.parseDevices();
		}
		assertEquals(1, devices.size());
		final Device device = devices.getFirst();
		device.vendorId = vendorId;
		device.productCode = EsiFileParser.toUnsignedDecimal(device.productCode);
		device.revisionNo = EsiFileParser.toUnsignedDecimal(device.revisionNo);
		return device;
	}

	/**
	 * Walk up from the test bundle location until {@code data/typelibrary} is
	 * found. Under PDE that is two parents above {@code tests/<bundle>}; under
	 * Tycho surefire the bundle is expanded under {@code target/work/...} and needs
	 * a longer walk.
	 */
	private static Path repositoryRoot() throws IOException, URISyntaxException {
		final Bundle bundle = FrameworkUtil.getBundle(EsiDeviceConfigInitialValueTest.class);
		final URL bundleRoot = FileLocator.toFileURL(bundle.getEntry("/")); //$NON-NLS-1$
		Path dir = Paths.get(bundleRoot.toURI()).toAbsolutePath().normalize();
		while (dir != null) {
			if (Files.isDirectory(dir.resolve("data/typelibrary"))) { //$NON-NLS-1$
				return dir;
			}
			dir = dir.getParent();
		}
		throw new IOException("Could not resolve repository root from test bundle location"); //$NON-NLS-1$
	}
}
