/*******************************************************************************
 * Copyright (c) 2026 Sichuan Qunyuan Technology Co., Ltd., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Zijun Tang - initial API and implementation
 *   Moritz Pflaum - device category and adapters per EtherCAT port type
 *******************************************************************************/
package org.eclipse.fordiac.ide.ethercat.model;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.fordiac.ide.ethercat.model.Pdo.PdoType;

public class Device {
	public String deviceType;
	public String oriDeviceType;
	public ArrayList<Pdo> rxPdoes;
	public ArrayList<Pdo> txPdoes;
	public ArrayList<Module> modules;
	public String comment;
	public int inputNums = 0;
	public int outputNums = 0;
	public String vendorId;
	public String productCode;
	public String revisionNo;

	public static final String ETH_ADAPTER_TYPE = "eclipse4diac::io::ethercat::ECEthAdapter"; //$NON-NLS-1$
	public static final String EBUS_ADAPTER_TYPE = "eclipse4diac::io::ethercat::ECEbusAdapter"; //$NON-NLS-1$
	public static final String SLOT_ADAPTER_TYPE = "eclipse4diac::io::ethercat::ECSlotAdapter"; //$NON-NLS-1$

	/** Role on the bus; it fixes the FB type and the port types of its adapters. */
	public enum DeviceCategory {
		/** RJ45 EtherCAT device: ECEthIn, ECEthOut. */
		GEN_Device,
		/**
		 * Modular device (MDP) with slots: ECEthIn, ECEthOut, ECSlotOut to its modules.
		 */
		GEN_Coupler,
		/**
		 * Terminal-bus coupler (e.g. EK1100): ECEthIn, ECEbusOut, ECEthOut (X2) if it
		 * has a second Ethernet port.
		 */
		GEN_EbusCoupler,
		/** E-Bus terminal (e.g. EL1008): ECEbusIn, ECEbusOut. */
		GEN_Terminal
	}

	/** Adapter pin of the generated FB type. */
	public record AdapterPin(String name, String type, String comment) {
	}

	public DeviceCategory deviceCategory;
	/**
	 * ESI physics, one character per ESC port starting with the input port 0 (Y =
	 * Ethernet, ESI port type MII; K = E-Bus; space = no port).
	 */
	public String physics = ""; //$NON-NLS-1$
	/**
	 * ESI port labels ({@code <Info><Port><Label>}, e.g. "X1 IN") by ESC port;
	 * empty where the ESI has none.
	 */
	public List<String> portLabels = List.of();

	public Device(final String deviceType) {
		this.deviceType = deviceType;
		rxPdoes = new ArrayList<>();
		txPdoes = new ArrayList<>();
		modules = new ArrayList<>();
	}

	public void setComment(final String comment) {
		this.comment = comment;
	}

	public void addPdo(final Pdo pdo) {
		if(pdo.pdoType == PdoType.RxPdo) {
			rxPdoes.add(pdo);
			outputNums += pdo.pdoEntries.size();
		} else if(pdo.pdoType == PdoType.TxPdo) {
			txPdoes.add(pdo);
			inputNums += pdo.pdoEntries.size();
		}
	}

	public void setDeviceCategory(final DeviceCategory deviceCategory) {
		this.deviceCategory = deviceCategory;
	}

	public void setOriDeviceType(final String oriDeviceType) {
		this.oriDeviceType = oriDeviceType;
	}

	public String getFBType() {
		final String base = switch (deviceCategory) {
		case GEN_Coupler -> "ECCoupler_"; //$NON-NLS-1$
		case GEN_EbusCoupler -> "ECEbusCoupler_"; //$NON-NLS-1$
		case GEN_Terminal -> "ECTerminal_"; //$NON-NLS-1$
		case GEN_Device -> "ECDevice_"; //$NON-NLS-1$
		};
		return base + inputNums + "_" + outputNums; //$NON-NLS-1$
	}

	public AdapterPin getSocket() {
		if (deviceCategory == DeviceCategory.GEN_Terminal) {
			return new AdapterPin("ECEbusIn", EBUS_ADAPTER_TYPE, portComment(0, "Upstream E-Bus")); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return new AdapterPin("ECEthIn", ETH_ADAPTER_TYPE, portComment(0, "Upstream Ethernet port")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	public List<AdapterPin> getPlugs() {
		final AdapterPin ethOut = new AdapterPin("ECEthOut", ETH_ADAPTER_TYPE, //$NON-NLS-1$
				portComment(physics.indexOf('Y', 1), "Downstream Ethernet port")); //$NON-NLS-1$
		final AdapterPin ebusOut = new AdapterPin("ECEbusOut", EBUS_ADAPTER_TYPE, //$NON-NLS-1$
				portComment(physics.indexOf('K', 1), "E-Bus to the next terminal")); //$NON-NLS-1$
		return switch (deviceCategory) {
		case GEN_Device -> List.of(ethOut);
		case GEN_Coupler -> List.of(ethOut, new AdapterPin("ECSlotOut", SLOT_ADAPTER_TYPE, "First module")); //$NON-NLS-1$ //$NON-NLS-2$
		case GEN_EbusCoupler -> hasEthOut() ? List.of(ebusOut, ethOut) : List.of(ebusOut);
		case GEN_Terminal -> List.of(ebusOut);
		};
	}

	/**
	 * Whether a terminal-bus coupler has a second Ethernet port (X2 OUT of an
	 * EK1100, not on an EK1100-0030).
	 */
	private boolean hasEthOut() {
		return physics.indexOf('Y', 1) > 0;
	}

	private String portComment(final int port, final String role) {
		final String label = (port >= 0 && port < portLabels.size()) ? portLabels.get(port) : null;
		return (label == null || label.isBlank()) ? role : label + ": " + role; //$NON-NLS-1$
	}
}
