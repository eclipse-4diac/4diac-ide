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
 *   Tim Grocki - physics of real ESIs, port positions without a port
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.ethercat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;

class EsiDevicePhysicsTest {

	private static EsiFileParser parser;
	private static Map<String, Device> devices;

	@BeforeAll
	static void parse() throws Exception {
		try (InputStream in = openFixture("data/esi/device-physics.xml")) { //$NON-NLS-1$
			parser = new EsiFileParser(in);
			devices = parser.parseDevices().stream()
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
	void unusedPortKeepsThePortPositions() {
		final Device device = devices.get("DriveWithEbusPort"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_EbusCoupler, device.deviceCategory);
		assertEquals(List.of(new AdapterPin("ECEbusOut", Device.EBUS_ADAPTER_TYPE, "E-Bus to the next terminal"), //$NON-NLS-1$ //$NON-NLS-2$
				new AdapterPin("ECEthOut", Device.ETH_ADAPTER_TYPE, "X05 OUT: Downstream Ethernet port")), //$NON-NLS-1$ //$NON-NLS-2$
				device.getPlugs());
	}

	@Test
	void safetySlotIsNotAPort() {
		final Device device = devices.get("DriveWithSafetySlot"); //$NON-NLS-1$
		assertEquals(DeviceCategory.GEN_Device, device.deviceCategory);
		assertEquals("ECDevice_0_0", device.getFBType()); //$NON-NLS-1$
		assertEquals(List.of(new AdapterPin("ECEthOut", Device.ETH_ADAPTER_TYPE, "X05 OUT: Downstream Ethernet port")), //$NON-NLS-1$ //$NON-NLS-2$
				device.getPlugs());
	}

	@Test
	void rolesThatAreNotSupportedAreNotImported() {
		assertFalse(devices.containsKey("EbusExtension")); //$NON-NLS-1$
		assertFalse(devices.containsKey("Junction")); //$NON-NLS-1$
		assertEquals(8, devices.size());
		assertEquals(List.of("EbusExtension (KY)", "Junction (KYKY)"), parser.getSkippedDevices()); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/** Physics and slots as they occur in real ESI files (example in the name). */
	@ParameterizedTest(name = "{0}: Physics \"{1}\", slots {2} -> {3}")
	@CsvSource(delimiter = '|', nullValues = "none", value = { //
			"EL1008       | KK     | false | ECTerminal", //
			"EK1100       | YKY    | false | ECEbusCoupler", //
			"EK1100-0030  | YK     | false | ECEbusCoupler", //
			"RJ45 drive   | YY     | false | ECDevice", //
			"ETG MDP      | YY     | true  | ECCoupler", //
			"EEPROM ESI   | none   | false | ECDevice", //
			"EK1110       | KY     | false | skipped", //
			"EK1122       | KYKY   | false | skipped" })
	void physicsOfRealEsis(final String example, final String physics, final boolean slots, final String fbType)
			throws Exception {
		final List<Device> parsed = parseOneDevice(physics, slots);
		if ("skipped".equals(fbType)) { //$NON-NLS-1$
			assertEquals(List.of(), parsed);
		} else {
			assertEquals(1, parsed.size());
			assertEquals(fbType + "_0_0", parsed.get(0).getFBType()); //$NON-NLS-1$
		}
	}

	/** Physics that no real ESI file has, at the edges of the rules. */
	@ParameterizedTest(name = "{0}: Physics \"{1}\" is skipped")
	@CsvSource(delimiter = '|', value = { //
			"no port 0              | ' YY'", //
			"only Ethernet, 4 ports | YYYY", //
			"two E-Bus outputs      | YKK", //
			"three Ethernet ports   | YKYY", //
			"unknown port type      | YX" })
	void physicsTheRulesReject(final String example, final String physics) throws Exception {
		assertEquals(List.of(), parseOneDevice(physics, false));
	}

	private static List<Device> parseOneDevice(final String physics, final boolean slots) throws Exception {
		return new EsiFileParser(
				new ByteArrayInputStream(esiWithOneDevice(physics, slots).getBytes(StandardCharsets.UTF_8)))
				.parseDevices();
	}

	private static String esiWithOneDevice(final String physics, final boolean slots) {
		final String physicsAttribute = physics == null ? "" : " Physics=\"" + physics + "\""; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		final String slotsElement = slots
				? "<Slots><Slot><Name>Slot 1</Name><ModuleIdent>#x100</ModuleIdent></Slot></Slots>" //$NON-NLS-1$
				: ""; //$NON-NLS-1$
		return "<EtherCATInfo><Vendor><Id>#x2</Id></Vendor><Descriptions><Devices><Device" + physicsAttribute //$NON-NLS-1$
				+ "><Type ProductCode=\"#x1\" RevisionNo=\"#x1\">Example</Type>" + slotsElement //$NON-NLS-1$
				+ "</Device></Devices></Descriptions></EtherCATInfo>"; //$NON-NLS-1$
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
