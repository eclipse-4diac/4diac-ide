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
import static org.junit.jupiter.api.Assertions.assertFalse;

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
import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.eclipse.fordiac.ide.ethercat.model.Device.AdapterPin;
import org.eclipse.fordiac.ide.ethercat.model.Device.DeviceCategory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;

class EsiDevicePhysicsTest {

	private static Map<String, Device> devices;

	@BeforeAll
	static void parse() throws Exception {
		try (InputStream in = openFixture("data/esi/device-physics.xml")) { //$NON-NLS-1$
			devices = new EsiFileParser(in).parseDevices().stream()
					.collect(Collectors.toMap(device -> device.oriDeviceType, Function.identity()));
		}
	}

	@Test
	void terminalBusCouplerIsEthInEbusOutEthOut() {
		final Device device = devices.get("TerminalBusCoupler"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_EbusCoupler, device.deviceCategory);
		assertEquals("ECEbusCoupler_0_0", device.getFBType()); //$NON-NLS-1$
		assertEquals(new AdapterPin("ECEthIn", Device.ETH_ADAPTER_TYPE, "X1 IN: Upstream Ethernet port"), //$NON-NLS-1$ //$NON-NLS-2$
				device.getSocket());
		assertEquals(List.of(new AdapterPin("ECEbusOut", Device.EBUS_ADAPTER_TYPE, "E-Bus to the next terminal"), //$NON-NLS-1$ //$NON-NLS-2$
				new AdapterPin("ECEthOut", Device.ETH_ADAPTER_TYPE, "X2 OUT: Downstream Ethernet port")), //$NON-NLS-1$ //$NON-NLS-2$
				device.getPlugs());
	}

	@Test
	void terminalBusCouplerWithOneEthernetPortHasNoEthOut() {
		final Device device = devices.get("TerminalBusCouplerWithoutX2"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_EbusCoupler, device.deviceCategory);
		assertEquals(List.of("ECEbusOut"), plugNames(device)); //$NON-NLS-1$
	}

	@Test
	void terminalIsEbusInEbusOut() {
		final Device device = devices.get("DigitalInputTerminal"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_Terminal, device.deviceCategory);
		assertEquals("ECTerminal_1_0", device.getFBType()); //$NON-NLS-1$
		assertEquals(new AdapterPin("ECEbusIn", Device.EBUS_ADAPTER_TYPE, "Upstream E-Bus"), device.getSocket()); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(new AdapterPin("ECEbusOut", Device.EBUS_ADAPTER_TYPE, "E-Bus to the next terminal")), //$NON-NLS-1$ //$NON-NLS-2$
				device.getPlugs());
	}

	@Test
	void rj45DeviceIsEthInEthOut() {
		final Device device = devices.get("CompactDevice"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_Device, device.deviceCategory);
		assertEquals("ECDevice_0_1", device.getFBType()); //$NON-NLS-1$
		assertEquals(new AdapterPin("ECEthIn", Device.ETH_ADAPTER_TYPE, "Upstream Ethernet port"), device.getSocket()); //$NON-NLS-1$ //$NON-NLS-2$
		assertEquals(List.of(new AdapterPin("ECEthOut", Device.ETH_ADAPTER_TYPE, "Downstream Ethernet port")), //$NON-NLS-1$ //$NON-NLS-2$
				device.getPlugs());
	}

	@Test
	void deviceWithoutPhysicsIsAnRj45Device() {
		final Device device = devices.get("DeviceWithoutPhysics"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_Device, device.deviceCategory);
		assertEquals(List.of("ECEthOut"), plugNames(device)); //$NON-NLS-1$
	}

	@Test
	void deviceWithSlotsIsAModularDeviceCoupler() {
		final Device device = devices.get("ModularDevice"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_Coupler, device.deviceCategory);
		assertEquals("ECCoupler_0_0", device.getFBType()); //$NON-NLS-1$
		assertEquals(Device.ETH_ADAPTER_TYPE, device.getSocket().type());
		assertEquals(List.of(new AdapterPin("ECEthOut", Device.ETH_ADAPTER_TYPE, "Downstream Ethernet port"), //$NON-NLS-1$ //$NON-NLS-2$
				new AdapterPin("ECSlotOut", Device.SLOT_ADAPTER_TYPE, "First module")), //$NON-NLS-1$ //$NON-NLS-2$
				device.getPlugs());
	}

	@Test
	void rolesThatAreNotSupportedAreNotImported() {
		assertFalse(devices.containsKey("EbusExtension")); //$NON-NLS-1$
		assertFalse(devices.containsKey("Junction")); //$NON-NLS-1$
		assertEquals(6, devices.size());
	}

	private static List<String> plugNames(final Device device) {
		return device.getPlugs().stream().map(AdapterPin::name).toList();
	}

	private static InputStream openFixture(final String bundlePath) throws IOException {
		final Bundle bundle = FrameworkUtil.getBundle(EsiDevicePhysicsTest.class);
		final URL url = FileLocator.find(bundle, new Path(bundlePath), null);
		if (url == null) {
			throw new IOException("Missing test fixture: " + bundlePath); //$NON-NLS-1$
		}
		return url.openStream();
	}
}
