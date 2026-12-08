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
 *   Tim Grocki - keep PDOs assigned to any sync manager
 *   Moritz Pflaum - names and comments from <Name>, report unreadable entries
 *******************************************************************************/
package org.eclipse.fordiac.ide.ethercat;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import org.eclipse.fordiac.ide.ethercat.model.Device;
import org.eclipse.fordiac.ide.ethercat.model.Module;
import org.eclipse.fordiac.ide.ethercat.model.Pdo;
import org.eclipse.fordiac.ide.ethercat.model.PdoEntry;
import org.eclipse.fordiac.ide.model.FordiacKeywords;
import org.eclipse.fordiac.ide.model.IdentifierVerifier;
import org.eclipse.fordiac.ide.model.util.XMLResourceOptions;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

public class EsiFileParser {

	private static final String VENDOR_ENGLISH_NAME_XPATH = "//Vendor/Name[@LcId='1033']/text()"; //$NON-NLS-1$
	private static final String VENDOR_NORMAL_NAME_XPATH = "//Vendor/Name/text()"; //$NON-NLS-1$
	private static final String VENDOR_ID_XPATH = "//Vendor/Id/text()"; //$NON-NLS-1$
	private static final String RX_PDO_TAG = "RxPdo"; //$NON-NLS-1$
	private static final String TX_PDO_TAG = "TxPdo"; //$NON-NLS-1$
	private static final String SYNC_MANAGER_ATTRIBUTE = "Sm"; //$NON-NLS-1$
	private static final Pattern SYNC_MANAGER_INDEX_PATTERN = Pattern.compile("\\+?[0-9]+"); //$NON-NLS-1$
	/**
	 * Maximum number of sync managers of an EtherCAT slave controller (SM0 to SM15,
	 * registers 0x0800 to 0x087F).
	 */
	private static final int MAX_SYNC_MANAGERS = 16;

	private Document document;
	private final List<String> warnings = new ArrayList<>();
	private XPath xpath;

	private static final Pattern NON_ALPHANUMERIC_PATTERN = Pattern.compile("[^a-zA-Z0-9_]"); //$NON-NLS-1$
	private static final Pattern TRAILING_UNDERSCORES_PATTERN = Pattern.compile("_+$"); //$NON-NLS-1$

	public static String replaceSpecialChars(final String input) {
		if (input == null) {
			return null;
		}
		String result = NON_ALPHANUMERIC_PATTERN.matcher(input).replaceAll("_"); //$NON-NLS-1$
		result = result.replaceAll("__+", "_"); //$NON-NLS-1$ //$NON-NLS-2$
		result = result.replaceAll("^_+", ""); //$NON-NLS-1$ //$NON-NLS-2$
		return TRAILING_UNDERSCORES_PATTERN.matcher(result).replaceAll(""); //$NON-NLS-1$
	}

	/**
	 * Turn an ESI type name into an IEC 61499 identifier. {@code requiredPrefix} is
	 * always applied (for example {@code M} for modules); pass {@code null} when
	 * the ESI name itself should be kept if it is already valid.
	 */
	public static String toTypeName(final String raw, final String requiredPrefix) {
		String body = replaceSpecialChars(raw);
		if (body == null || body.isEmpty()) {
			body = "Type"; //$NON-NLS-1$
		}
		String name = requiredPrefix == null || requiredPrefix.isEmpty() ? body : requiredPrefix + "_" + body; //$NON-NLS-1$
		if (Character.isDigit(name.charAt(0)) || FordiacKeywords.isReservedKeyword(name)) {
			name = "D_" + name; //$NON-NLS-1$
		}
		if (IdentifierVerifier.verifyIdentifier(name).isPresent()) {
			name = "Type_" + body; //$NON-NLS-1$
		}
		if (IdentifierVerifier.verifyIdentifier(name).isPresent()) {
			return "D_Type"; //$NON-NLS-1$
		}
		return name;
	}

	public EsiFileParser(final String esiFile) throws EsiParseException {
		this(new File(esiFile));
	}

	public EsiFileParser(final File esiFile) throws EsiParseException {
		try(FileInputStream fis = new FileInputStream(esiFile)) {
			init(fis);
		} catch(final IOException e) {
			throw new EsiParseException(Messages.EsiFileParser_ReadFileErrorPrefix + esiFile.getPath(), e);
		}
	}

	public EsiFileParser(final InputStream inputStream) throws EsiParseException {
		init(inputStream);
	}

	private void init(final InputStream inputStream) throws EsiParseException {
		try {
			final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			configureSecureXml(factory);
			final DocumentBuilder builder = factory.newDocumentBuilder();
			document = builder.parse(inputStream);
			xpath = XPathFactory.newInstance().newXPath();
		} catch(final ParserConfigurationException | SAXException | IOException e) {
			throw new EsiParseException(Messages.EsiFileParser_ParseFileError, e);
		}
	}

	public String getVendorName() {
		try {
			String name = (String) xpath.evaluate(VENDOR_ENGLISH_NAME_XPATH, document, XPathConstants.STRING);
			if(name.isEmpty()) {
				name = (String) xpath.evaluate(VENDOR_NORMAL_NAME_XPATH, document, XPathConstants.STRING);
			}
			return (name != null && !name.trim().isEmpty()) ? name.trim() : null;
		} catch(final XPathExpressionException e) {
			return null;
		}
	}

	public String getVendorId() {
		try {
			final String vendorId = (String) xpath.evaluate(VENDOR_ID_XPATH, document, XPathConstants.STRING);
			return (vendorId != null && !vendorId.trim().isEmpty()) ? vendorId.trim() : null;
		} catch(final XPathExpressionException e) {
			return null;
		}
	}

	public ArrayList<Device> parseDevices() {
		final ArrayList<Device> devices = new ArrayList<>();
		try {
			final NodeList deviceNodes = (NodeList) xpath.evaluate("//Device", document, XPathConstants.NODESET); //$NON-NLS-1$
			for(int i = 0; i < deviceNodes.getLength(); i++) {
				final Device device = parseDevice((Element) deviceNodes.item(i));
				if(device != null) {
					devices.add(device);
				}
			}
		} catch(final XPathExpressionException e) {
			// ignore and return parsed part
		}
		return devices;
	}

	public ArrayList<Module> parseModulesCatalog() {
		final ArrayList<Module> modules = new ArrayList<>();
		try {
			final NodeList moduleNodes = (NodeList) xpath.evaluate("//Modules/Module", document, XPathConstants.NODESET); //$NON-NLS-1$
			for(int i = 0; i < moduleNodes.getLength(); i++) {
				final Module module = parseModule((Element) moduleNodes.item(i));
				if(module != null) {
					modules.add(module);
				}
			}
		} catch(final XPathExpressionException e) {
			// ignore and return parsed part
		}
		return modules;
	}

	private Device parseDevice(final Element deviceElement) {
		try {
			final Element typeElement = (Element) deviceElement.getElementsByTagName("Type").item(0); //$NON-NLS-1$
			if(typeElement == null) {
				return null;
			}

			final String deviceName = getName(deviceElement);
			String originalDeviceType = typeElement.getTextContent();
			if (originalDeviceType == null || originalDeviceType.isBlank()) {
				originalDeviceType = deviceName;
			}
			final String deviceType = toTypeName(originalDeviceType, null);
			final Device device = new Device(deviceType);
			device.setOriDeviceType(originalDeviceType);

			parseDevicePdos(deviceElement, device);

			final Element commentElement = getChild(deviceElement, "Comment"); //$NON-NLS-1$
			final String comment = commentElement != null ? commentElement.getTextContent() : deviceName;
			if (comment != null) {
				device.setComment(comment);
			}
			device.productCode = typeElement.getAttribute("ProductCode"); //$NON-NLS-1$
			device.revisionNo = typeElement.getAttribute("RevisionNo"); //$NON-NLS-1$
			device.setDeviceCategory(
					hasSlots(deviceElement) ? Device.DeviceCategory.GEN_Coupler : Device.DeviceCategory.GEN_Device);
			return device;
		} catch(final Exception e) {
			return null;
		}
	}

	private static boolean hasSlots(final Element deviceElement) {
		final NodeList slotsNodes = deviceElement.getElementsByTagName("Slots"); //$NON-NLS-1$
		for(int i = 0; i < slotsNodes.getLength(); i++) {
			final Element slotsElement = (Element) slotsNodes.item(i);
			if(slotsElement.getElementsByTagName("Slot").getLength() > 0) { //$NON-NLS-1$
				return true;
			}
		}
		return false;
	}

	private void parseDevicePdos(final Element deviceElement, final Device device) {
		final NodeList childNodes = deviceElement.getChildNodes();
		for(int i = 0; i < childNodes.getLength(); i++) {
			if(!(childNodes.item(i) instanceof Element)) {
				continue;
			}
			final Element childElement = (Element) childNodes.item(i);
			final String tagName = childElement.getTagName();
			if ((RX_PDO_TAG.equals(tagName) || TX_PDO_TAG.equals(tagName)) && isAssignedToSyncManager(childElement)) {
				final Pdo.PdoType pdoType = RX_PDO_TAG.equals(tagName) ? Pdo.PdoType.RxPdo : Pdo.PdoType.TxPdo;
				final Pdo pdo = parsePdo(childElement, pdoType, device.deviceType);
				if (pdo != null) {
					device.addPdo(pdo);
				}
			}
		}
	}

	private Module parseModule(final Element moduleElement) {
		try {
			final Element typeElement = (Element) moduleElement.getElementsByTagName("Type").item(0); //$NON-NLS-1$
			final String moduleIdent = typeElement.getAttribute("ModuleIdent"); //$NON-NLS-1$
			final String moduleName = getName(moduleElement);
			final String typeText = typeElement.getTextContent();
			final String moduleType = toTypeName(typeText == null || typeText.isBlank() ? moduleName : typeText, "M"); //$NON-NLS-1$
			final Module module = new Module(moduleType);

			final Element commentElement = getChild(moduleElement, "Comment"); //$NON-NLS-1$
			final String comment = commentElement != null ? commentElement.getTextContent() : moduleName;
			if (comment != null) {
				module.setComment(comment);
			}
			module.setModuleIdent(moduleIdent);
			parseModulePdos(moduleElement, module);
			return module;
		} catch(final Exception e) {
			return null;
		}
	}

	private void parseModulePdos(final Element moduleElement, final Module module) {
		final NodeList childNodes = moduleElement.getChildNodes();
		for(int i = 0; i < childNodes.getLength(); i++) {
			if(!(childNodes.item(i) instanceof Element)) {
				continue;
			}
			final Element childElement = (Element) childNodes.item(i);
			final String tagName = childElement.getTagName();
			if (!isAssignedToSyncManager(childElement)) {
				continue;
			}
			if (RX_PDO_TAG.equals(tagName)) {
				final Pdo pdo = parsePdo(childElement, Pdo.PdoType.RxPdo, module.moduleType);
				if(pdo != null) {
					module.addPdo(pdo);
				}
			} else if (TX_PDO_TAG.equals(tagName)) {
				final Pdo pdo = parsePdo(childElement, Pdo.PdoType.TxPdo, module.moduleType);
				if(pdo != null) {
					module.addPdo(pdo);
				}
			}
		}
	}

	/**
	 * Returns whether the Sm attribute of the PDO is a usable sync manager index:
	 * optional "+" and decimal digits, below the maximum number of sync managers.
	 * PDOs without such an index are not part of the process image.
	 */
	private static boolean isAssignedToSyncManager(final Element pdoElement) {
		final String sm = pdoElement.getAttribute(SYNC_MANAGER_ATTRIBUTE).strip();
		if (!SYNC_MANAGER_INDEX_PATTERN.matcher(sm).matches()) {
			return false;
		}
		try {
			return Integer.parseInt(sm) < MAX_SYNC_MANAGERS;
		} catch (final NumberFormatException e) {
			return false;
		}
	}

	private Pdo parsePdo(final Element pdoElement, final Pdo.PdoType pdoType, final String ownerName) {
		try {
			final Element nameElement = (Element) pdoElement.getElementsByTagName("Name").item(0); //$NON-NLS-1$
			final String pdoName = (nameElement != null) ? nameElement.getTextContent() : "Unknown Pdo"; //$NON-NLS-1$
			final Pdo pdo = new Pdo(pdoName, pdoType);
			final NodeList childNodes = pdoElement.getChildNodes();
			for(int i = 0; i < childNodes.getLength(); i++) {
				if(!(childNodes.item(i) instanceof Element)) {
					continue;
				}
				final Element childElement = (Element) childNodes.item(i);
				if ("Entry".equals(childElement.getTagName()) && isPdoEntryValidate(childElement, ownerName, pdoName)) { //$NON-NLS-1$
					final PdoEntry entry = parsePdoEntry(childElement, pdoName, pdoType);
					if(entry != null) {
						pdo.addEntry(entry);
					}
				}
			}
			return pdo;
		} catch(final Exception e) {
			return null;
		}
	}

	private boolean isPdoEntryValidate(final Element entryElement, final String ownerName, final String pdoName) {
		if(entryElement == null) {
			return false;
		}
		final Element indexElement = (Element) entryElement.getElementsByTagName("Index").item(0); //$NON-NLS-1$
		if(indexElement == null) {
			return false;
		}
		final BigInteger index = parseNumber(indexElement.getTextContent());
		if (index == null) {
			warnings.add(MessageFormat.format(Messages.EsiFileParser_InvalidEntryIndex, ownerName, pdoName,
					indexElement.getTextContent()));
			return false;
		}
		return index.signum() != 0;
	}

	/**
	 * Warnings about ESI content that could not be imported (one line per skipped
	 * element).
	 */
	public List<String> getWarnings() {
		return Collections.unmodifiableList(warnings);
	}

	private static Element getChild(final Element parent, final String tagName) {
		for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof final Element element && tagName.equals(element.getTagName())) {
				return element;
			}
		}
		return null;
	}

	/**
	 * English {@code <Name>} child (LcId 1033) if present, otherwise the first
	 * {@code <Name>} child.
	 */
	private static String getName(final Element parent) {
		Element first = null;
		for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (node instanceof final Element element && "Name".equals(element.getTagName())) { //$NON-NLS-1$
				if ("1033".equals(element.getAttribute("LcId"))) { //$NON-NLS-1$ //$NON-NLS-2$
					return element.getTextContent();
				}
				if (first == null) {
					first = element;
				}
			}
		}
		return first != null ? first.getTextContent() : null;
	}

	private PdoEntry parsePdoEntry(final Element entryElement, final String pdoName, final Pdo.PdoType pdoType) {
		try {
			final Element nameElement = (Element) entryElement.getElementsByTagName("Name").item(0); //$NON-NLS-1$
			final String entryName = (nameElement != null) ? nameElement.getTextContent() : "Unknown Entry"; //$NON-NLS-1$

			final Element commentElement = (Element) entryElement.getElementsByTagName("Comment").item(0); //$NON-NLS-1$
			String comment = commentElement == null ? entryName + "(" + pdoName + ")" : commentElement.getTextContent(); //$NON-NLS-1$ //$NON-NLS-2$

			final Element dataTypeElement = (Element) entryElement.getElementsByTagName("DataType").item(0); //$NON-NLS-1$
			final String dataTypeContent = dataTypeElement != null ? dataTypeElement.getTextContent() : ""; //$NON-NLS-1$

			if("BOOL".equals(dataTypeContent)) { //$NON-NLS-1$
				comment += pdoType == Pdo.PdoType.TxPdo ? ", map to an IX" : ", map to a QX"; //$NON-NLS-1$ //$NON-NLS-2$
			} else if("USINT".equals(dataTypeContent) || "SINT".equals(dataTypeContent)) { //$NON-NLS-1$ //$NON-NLS-2$
				comment += pdoType == Pdo.PdoType.TxPdo ? ", map to an IB" : ", map to a QB"; //$NON-NLS-1$ //$NON-NLS-2$
			} else if("UINT".equals(dataTypeContent) || "INT".equals(dataTypeContent)) { //$NON-NLS-1$ //$NON-NLS-2$
				comment += pdoType == Pdo.PdoType.TxPdo ? ", map to an IW" : ", map to a QW"; //$NON-NLS-1$ //$NON-NLS-2$
			} else if("UDINT".equals(dataTypeContent) || "DINT".equals(dataTypeContent)) { //$NON-NLS-1$ //$NON-NLS-2$
				comment += pdoType == Pdo.PdoType.TxPdo ? ", map to an ID" : ", map to a QD"; //$NON-NLS-1$ //$NON-NLS-2$
			} else if("ULINT".equals(dataTypeContent) || "LINT".equals(dataTypeContent)) { //$NON-NLS-1$ //$NON-NLS-2$
				comment += pdoType == Pdo.PdoType.TxPdo ? ", map to an IL" : ", map to a QL"; //$NON-NLS-1$ //$NON-NLS-2$
			}
			return new PdoEntry(entryName, comment);
		} catch(final Exception e) {
			return null;
		}
	}

	private static void configureSecureXml(final DocumentBuilderFactory factory) throws ParserConfigurationException {
		for (final var feature : XMLResourceOptions.XML_PARSER_FEATURES.entrySet()) {
			factory.setFeature(String.valueOf(feature.getKey()), Boolean.TRUE.equals(feature.getValue()));
		}
		for (final var property : XMLResourceOptions.XML_PARSER_PROPERTIES.entrySet()) {
			factory.setAttribute(String.valueOf(property.getKey()), property.getValue());
		}
	}

	/**
	 * Parses an ESI number ({@code #x1A00}, {@code 0x1A00} or decimal);
	 * {@code null} if it is not a number. Some vendor ESIs write {@code #x0x6041};
	 * FORTE reads that as 0x6041 (strtoul with base 16 accepts the second prefix),
	 * so it is accepted here as well to keep the pins of IDE and runtime aligned.
	 */
	public static BigInteger parseNumber(final String value) {
		if(value == null) {
			return null;
		}
		String raw = value.trim();
		int radix = 10;
		if(raw.startsWith("#x") || raw.startsWith("#X")) { //$NON-NLS-1$ //$NON-NLS-2$
			raw = raw.substring(2);
			radix = 16;
		}
		if (raw.startsWith("0x") || raw.startsWith("0X")) { //$NON-NLS-1$ //$NON-NLS-2$
			raw = raw.substring(2);
			radix = 16;
		}
		try {
			return new BigInteger(raw, radix);
		} catch(final NumberFormatException e) {
			return null;
		}
	}

	public static String toUnsignedDecimal(final String value) {
		final BigInteger number = parseNumber(value);
		return number != null ? number.toString(10) : "0"; //$NON-NLS-1$
	}

	/** Hex suffix without leading zeros, e.g. {@code #x001022cf} → {@code 1022CF}. */
	public static String toUnsignedHexSuffix(final String value) {
		final BigInteger number = parseNumber(value);
		return number != null ? number.toString(16).toUpperCase() : "0"; //$NON-NLS-1$
	}

	public static class EsiParseException extends Exception {
		private static final long serialVersionUID = 1L;

		public EsiParseException(final String message) {
			super(message);
		}

		public EsiParseException(final String message, final Throwable cause) {
			super(message, cause);
		}
	}
}
