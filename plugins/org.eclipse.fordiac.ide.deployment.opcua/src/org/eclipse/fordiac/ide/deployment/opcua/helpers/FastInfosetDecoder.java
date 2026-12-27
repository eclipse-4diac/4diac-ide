package org.eclipse.fordiac.ide.deployment.opcua.helpers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import org.eclipse.fordiac.ide.deployment.devResponse.Data;
import org.eclipse.fordiac.ide.deployment.devResponse.DevResponseFactory;
import org.eclipse.fordiac.ide.deployment.devResponse.FB;
import org.eclipse.fordiac.ide.deployment.devResponse.Port;
import org.eclipse.fordiac.ide.deployment.devResponse.Resource;
import org.eclipse.fordiac.ide.deployment.devResponse.Response;
import org.eclipse.fordiac.ide.deployment.devResponse.Watches;
import org.eclipse.milo.opcua.stack.core.types.builtin.ByteString;

public class FastInfosetDecoder {

	private final ByteString encodedResponse;
	private int currentPos;
	private int pendingTerminators;

	public FastInfosetDecoder(final ByteString response) {
		this.encodedResponse = response;
		currentPos = 0;
		pendingTerminators = 0;
	}

	public Response decode() throws IOException {
		if (encodedResponse.isNullOrEmpty()) {
			return Constants.EMPTY_RESPONSE;
		}
		final Response response = DevResponseFactory.eINSTANCE.createResponse();
		final Watches watches = DevResponseFactory.eINSTANCE.createWatches();
		response.setWatches(watches);

		int tag;
		while ((tag = nextTagOrEnd()) != -1) {
			if (tag != Constants.FI_ELEM_RESOURCE) {
				throw new IOException("Expected Resource element (0x%s), Actual: 0x%s" //$NON-NLS-1$
						.formatted(Integer.toHexString(Constants.FI_ELEM_RESOURCE), Integer.toHexString(tag)));
			}
			watches.getResources().add(readResourceElement());
		}
		return response;
	}

	private Resource readResourceElement() throws IOException {
		final Resource resource = DevResponseFactory.eINSTANCE.createResource();
		resource.setName(readElementName());

		int tag;
		while ((tag = nextTagOrEnd()) != -1) {
			if (tag != Constants.FI_ELEM_FB) {
				throw new IOException("Expected FB element (0x%s), Actual: 0x%s" //$NON-NLS-1$
						.formatted(Integer.toHexString(Constants.FI_ELEM_FB), Integer.toHexString(tag)));
			}
			resource.getFbs().add(readFBElement());
		}
		return resource;
	}

	private FB readFBElement() throws IOException {
		final FB fb = DevResponseFactory.eINSTANCE.createFB();
		fb.setName(readElementName());

		int tag;
		while ((tag = nextTagOrEnd()) != -1) {
			if (tag != Constants.FI_ELEM_PORT) {
				throw new IOException("Expected Port element (0x%s), Actual: 0x%s" //$NON-NLS-1$
						.formatted(Integer.toHexString(Constants.FI_ELEM_PORT), Integer.toHexString(tag)));
			}
			fb.getPorts().add(readPortElement());
		}
		return fb;
	}

	private Port readPortElement() throws IOException {
		final Port port = DevResponseFactory.eINSTANCE.createPort();
		port.setName(readElementName());

		int tag;
		while ((tag = nextTagOrEnd()) != -1) {
			if (tag != Constants.FI_ELEM_DATA) {
				throw new IOException("Expected Data element (0x%s), Actual: 0x%s" //$NON-NLS-1$
						.formatted(Integer.toHexString(Constants.FI_ELEM_DATA), Integer.toHexString(tag)));
			}
			port.getDataValues().add(readData());
		}
		return port;
	}

	private Data readData() throws IOException {
		final Data data = DevResponseFactory.eINSTANCE.createData();
		int attribute;
		while ((attribute = nextAttributeOrEnd()) != -1) {
			switch (attribute) {
			case Constants.FI_ATTR_VALUE -> data.setValue(readValueAttribute());
			case Constants.FI_ATTR_FORCED -> {
				final String forced = readValueAttribute();
				data.setForced(forced.toLowerCase());
			}
			default -> throw new IOException("Expected Value (0x%s) or Forced (0x%s) Attribute, Actual: 0x%s" //$NON-NLS-1$
					.formatted(Integer.toHexString(Constants.FI_ATTR_VALUE),
							Integer.toHexString(Constants.FI_ATTR_FORCED), Integer.toHexString(attribute)));
			}
		}
		final int tag = nextTagOrEnd();
		if (tag != -1) {
			throw new IOException("Expected Terminator for Data element (0x%s), Actual: 0x%s" //$NON-NLS-1$
					.formatted(Integer.toHexString(Constants.FI_TERMINATOR_DOUBLE), Integer.toHexString(tag)));
		}
		return data;
	}

	private String readElementName() throws IOException {
		String name;
		int attribute = nextAttributeOrEnd();
		if (attribute != Constants.FI_ATTR_NAME) {
			throw new IOException("Expected Name Attribute (0x%s), Actual: 0x%s" //$NON-NLS-1$
					.formatted(Integer.toHexString(Constants.FI_ATTR_NAME), Integer.toHexString(attribute)));
		}
		name = readNameAttributeValue();

		attribute = nextAttributeOrEnd(); // Consume Attribute Terminator
		if (attribute != -1) {
			throw new IOException("Expected Terminator for Name Attribute (0x%s), Actual: 0x%s" //$NON-NLS-1$
					.formatted(Integer.toHexString(Constants.FI_TERMINATOR_SINGLE), Integer.toHexString(attribute)));
		}
		return name;
	}

	private String readNameAttributeValue() throws IOException {
		final int value = readNextByte();
		if ((value & 0xF0) == Constants.FI_BITMASK_UTF8) {
			final int length = readAttributePayloadLength(value);
			final String retVal = new String(encodedResponse.bytes(), currentPos, length, StandardCharsets.UTF_8);
			currentPos += length;
			return retVal;
		}
		throw new IOException("Unsupported Attribute Encoding: 0x%s" //$NON-NLS-1$
				.formatted(Integer.toHexString(value)));
	}

	private int readAttributePayloadLength(final int value) throws IOException {
		final int low = value & 0x0F;
		if (low < Constants.FI_BITMASK_LENGTH_ENCODING_8BIT) {
			return low + Constants.FI_LENGTH_LOWER_BOUND_3BIT;
		}
		if (low == Constants.FI_BITMASK_LENGTH_ENCODING_8BIT) {
			return readNextByte() + Constants.FI_LENGTH_LOWER_BOUND_8BIT;

		}
		if (low == Constants.FI_BITMASK_LENGTH_ENCODING_32BIT) {
			return readInt() + Constants.FI_LENGTH_LOWER_BOUND_32BIT;
		}
		throw new IOException("Invalid Payload length: %d".formatted(low)); //$NON-NLS-1$
	}

	private String readValueAttribute() {
		final int asn1Tag = readNextByte();
		return decodeFbdkAsn1(asn1Tag);
	}

	private String decodeFbdkAsn1(final int asn1Tag) {
		return switch (asn1Tag) {
		case Constants.FI_ASN1_BOOL_FALSE -> "FALSE"; //$NON-NLS-1$
		case Constants.FI_ASN1_BOOL_TRUE -> "TRUE"; //$NON-NLS-1$
		case Constants.FI_ASN1_UDINT -> Integer.toUnsignedString(readInt());
		default -> ""; //$NON-NLS-1$
		};
	}

	private int readInt() {
		final int value = ByteBuffer.wrap(encodedResponse.bytes(), currentPos, Integer.BYTES).getInt();
		currentPos += Integer.BYTES;
		return value;
	}

	private int readNextByte() {
		return Byte.toUnsignedInt(encodedResponse.byteAt(currentPos++));
	}

	private int nextTagOrEnd() {
		if (pendingTerminators > 0) {
			pendingTerminators--;
			return -1;
		}
		if (currentPos >= encodedResponse.length()) {
			return -1;
		}
		final int nextTag = readNextByte();
		if (nextTag == Constants.FI_TERMINATOR_SINGLE) {
			return -1;
		}
		if (nextTag == Constants.FI_TERMINATOR_DOUBLE) {
			pendingTerminators = 1;
			return -1;
		}
		return nextTag;
	}

	private int nextAttributeOrEnd() {
		final int nextAttribute = readNextByte();
		if (nextAttribute == Constants.FI_TERMINATOR_SINGLE) {
			return -1;
		}
		if (nextAttribute == Constants.FI_TERMINATOR_DOUBLE) {
			pendingTerminators = 1;
			return -1;
		}
		return nextAttribute;
	}
}
