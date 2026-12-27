/*******************************************************************************
 * Copyright (c) 2022, 2024 Markus Meingast, Johannes Kepler University Linz
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Markus Meingast
 *     - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.deployment.opcua.helpers;

import java.util.AbstractMap;
import java.util.Map;

import org.eclipse.fordiac.ide.deployment.devResponse.DevResponseFactory;
import org.eclipse.fordiac.ide.deployment.devResponse.Response;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;

public class Constants {

	/** OPCUA Nodes **/
	/* Root Node */
	public static final NodeId MGMT_NODE = new NodeId(1, "IEC61499Mgmt"); //$NON-NLS-1$

	public static final NodeId CREATE_RESOURCE_NODE = new NodeId(1, "createResource"); //$NON-NLS-1$
	public static final NodeId CREATE_FB_NODE = new NodeId(1, "createFB"); //$NON-NLS-1$
	public static final NodeId CREATE_CONNECTION_NODE = new NodeId(1, "createConnection"); //$NON-NLS-1$
	public static final NodeId WRITE_DEVICE_NODE = new NodeId(1, "writeDevice"); //$NON-NLS-1$
	public static final NodeId WRITE_RESOURCE_NODE = new NodeId(1, "writeResource"); //$NON-NLS-1$
	public static final NodeId WRITE_FB_NODE = new NodeId(1, "writeFB"); //$NON-NLS-1$
	public static final NodeId START_DEVICE_NODE = new NodeId(1, "startDevice"); //$NON-NLS-1$
	public static final NodeId START_RESOURCE_NODE = new NodeId(1, "startResource"); //$NON-NLS-1$
	public static final NodeId START_FB_NODE = new NodeId(1, "startFB"); //$NON-NLS-1$
	public static final NodeId KILL_DEVICE_NODE = new NodeId(1, "killDevice"); //$NON-NLS-1$
	public static final NodeId KILL_RESOURCE_NODE = new NodeId(1, "killResource"); //$NON-NLS-1$
	public static final NodeId DELETE_RESOURCE_NODE = new NodeId(1, "deleteResource"); //$NON-NLS-1$
	public static final NodeId DELETE_FB_NODE = new NodeId(1, "deleteFB"); //$NON-NLS-1$
	public static final NodeId DELETE_CONNECTION_NODE = new NodeId(1, "deleteConnection"); //$NON-NLS-1$
	public static final NodeId ADD_WATCH_NODE = new NodeId(1, "addWatch"); //$NON-NLS-1$
	public static final NodeId READ_WATCHES_NODE = new NodeId(1, "readWatches"); //$NON-NLS-1$
	public static final NodeId REMOVE_WATCH_NODE = new NodeId(1, "removeWatch"); //$NON-NLS-1$
	public static final NodeId TRIGGER_EVENT_NODE = new NodeId(1, "triggerEvent"); //$NON-NLS-1$
	public static final NodeId FORCE_VALUE_NODE = new NodeId(1, "forceValue"); //$NON-NLS-1$
	public static final NodeId CLEAR_FORCE_NODE = new NodeId(1, "clearForce"); //$NON-NLS-1$
	public static final NodeId QUERY_RESOURCES_NODE = new NodeId(1, "queryResources"); //$NON-NLS-1$
	public static final NodeId QUERY_FB_TYPE_NODE = new NodeId(1, "queryFBType"); //$NON-NLS-1$
	public static final NodeId QUERY_DATA_TYPE_NODE = new NodeId(1, "queryDataType"); //$NON-NLS-1$
	public static final NodeId QUERY_GLOBAL_CONST_TYPE_NODE = new NodeId(1, "queryGlobalConstType"); //$NON-NLS-1$

	public static final NodeId READ_TRACES_NODE = new NodeId(1, "Read Traces"); //$NON-NLS-1$
	public static final NodeId REPLAY_NEXT_EVENT_NODE = new NodeId(1, "Replay Next Event"); //$NON-NLS-1$

	/** Deployment Console Messages **/
	public static final String CREATE_RESOURCE_INSTANCE = "<Request Action=\"CREATE RESOURCE\"><FB Name=\"{0}\" Type=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String CREATE_FB_INSTANCE = "<Request Action=\"CREATE FB\"><FB Name=\"{0}\" Type=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String CREATE_CONNECTION = "<Request Action=\"CREATE CONNECTION\"><Connection Destination=\"{0}\" Source=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String WRITE_DEVICE_PARAMETER = "<Request Action=\"WRITE DEVICE\"><Name=\"{0}\" Value=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String WRITE_RESOURCE_PARAMETER = "<Request Action=\"WRITE RESOURCE\"><Name=\"{0}\" Value=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String WRITE_FB_PARAMETER = "<Request Action=\"WRITE FB\"><Connection Destination=\"{0}\" Source=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String START_DEVICE = "<Request Action=\"START DEVICE\"/>"; //$NON-NLS-1$
	public static final String START_RESOURCE = "<Request Action=\"START RESOURCE\"/>"; //$NON-NLS-1$
	public static final String START_FB = "<Request Action=\"START FB\"><FB Name=\"{0}\" Type=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String KILL_DEVICE = "<Request Action=\"KILL DEVICE\"/>"; //$NON-NLS-1$
	public static final String KILL_RESOURCE = "<Request Action=\"KILL RESOURCE\"/>"; //$NON-NLS-1$
	public static final String DELETE_RESOURCE = "<Request Action=\"DELETE RESOURCE\"><FB Name=\"{0}\" Type=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String DELETE_FB_INSTANCE = "<Request Action=\"DELETE FB\"><FB Name=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String DELETE_CONNECTION = "<Request Action=\"DELETE CONNECTION\"><Connection Destination=\"{0}\" Source=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String ADD_WATCH = "<Request Action=\"ADD WATCH\"><Connection Destination=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String READ_WATCHES = "<Request Action=\"READ\"><Watches/></Request>"; //$NON-NLS-1$
	public static final String REMOVE_WATCH = "<Request Action=\"REMOVE WATCH\"><Connection Destination=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String TRIGGER_EVENT = "<Request Action=\"WRITE\"><Connection Destination=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String FORCE_VALUE = "<Request Action=\"WRITE\"><Connection Destination=\"{0}\" Value=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String CLEAR_FORCE = "<Request Action=\"WRITE\"><Connection Destination=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String QUERY_RESOURCES = "<Request Action=\"QUERY\"></Request>"; //$NON-NLS-1$
	public static final String QUERY_FB_TYPE = "<Request Action=\"QUERY\"><FBType Name=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String QUERY_DATA_TYPE = "<Request Action=\"QUERY\"><DataType Name=\"{0}\" /></Request>"; //$NON-NLS-1$
	public static final String QUERY_GLOBAL_CONST_TYPE = "<Request Action=\"QUERY\"><GlobalConstType Name=\"{0}\" /></Request>"; //$NON-NLS-1$

	public static final String READ_TRACES = "<Request Action=\"READ TRACES\"><Connection Destination=\"{0}\" Source=\"{1}\" /></Request>"; //$NON-NLS-1$
	public static final String REPLAY_NEXT_EVENT = "<Request Action=\"REPLAY NEXT EVENT\"><Connection Destination=\"{0}\"/></Request>"; //$NON-NLS-1$

	public static final String RESPONSE = "<Response Reason=\"{0}\"/>"; //$NON-NLS-1$
	public static final String RESPONSE_WITH_ARGUMENT = "<Response Reason=\"{0}\">{1}</Response>"; //$NON-NLS-1$

	public static final String WATCHES_RESPONSE = "<Response>\n  <Watches>\n    {0}\n  </Watches>\n</Response>"; //$NON-NLS-1$
	public static final String QUERY_RESPONSE = "<Response>\n  <FBList>\n    {0}\n  </FBList>\n</Response>"; //$NON-NLS-1$
	public static final String QUERY_TYPE_RESPONSE = "<Response>\n  {0}\n</Response>"; //$NON-NLS-1$
	public static final Response EMPTY_RESPONSE;

	public static final String FB_NAME_FORMAT = "{0}{1}"; //$NON-NLS-1$
	public static final String FB_PORT_NAME_FORMAT = "{0}{1}.{2}{3}"; //$NON-NLS-1$

	/* IEC61499 Status Codes */
	public static final String MGM_RESPONSE_READY = "Ready"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_BAD_PARAMS = "BadParams"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_LOCAL_TERMINATION = "LocalTermination"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_SYSTEM_TERMINATION = "SystemTermination"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_NOT_READY = "NotReady"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_UNSUPPORTED_CMD = "UnsupportedCmd"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_UNSUPPORTED_TYPE = "UnsupportedType"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_NO_SUCH_OBJECT = "NoSuchObject"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_INVALID_OBJECT = "InvalidObject"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_INVALID_OPERATION = "InvalidOperation"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_INVALID_STATE = "InvalidState"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_OVERFLOW = "Overflow"; //$NON-NLS-1$
	public static final String MGM_RESPONSE_UNKNOWN = "Unknown"; //$NON-NLS-1$

	public static final Map<Long, String> RESPONSE_MAP = Map.ofEntries(
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCode.GOOD.getValue()), MGM_RESPONSE_READY),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_InvalidArgument), MGM_RESPONSE_BAD_PARAMS),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_Shutdown), MGM_RESPONSE_LOCAL_TERMINATION),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_ResourceUnavailable),
					MGM_RESPONSE_SYSTEM_TERMINATION),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_StateNotActive), MGM_RESPONSE_NOT_READY),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_NotImplemented), MGM_RESPONSE_UNSUPPORTED_CMD),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_DataTypeIdUnknown),
					MGM_RESPONSE_UNSUPPORTED_TYPE),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_NotFound), MGM_RESPONSE_NO_SUCH_OBJECT),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_NotSupported), MGM_RESPONSE_INVALID_OBJECT),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_RequestNotAllowed),
					MGM_RESPONSE_INVALID_OPERATION),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_InvalidState), MGM_RESPONSE_INVALID_STATE),
			new AbstractMap.SimpleEntry<>(Long.valueOf(StatusCodes.Bad_TcpNotEnoughResources), MGM_RESPONSE_OVERFLOW));

	/* Fast Infoset Constants */

	public static final int FI_ELEM_RESOURCE = 0x40;
	public static final int FI_ELEM_FB = 0x41;
	public static final int FI_ELEM_PORT = 0x42;
	public static final int FI_ELEM_DATA = 0x43;

	public static final int FI_ATTR_NAME = 0x00;
	public static final int FI_ATTR_VALUE = 0x01;
	public static final int FI_ATTR_FORCED = 0x02;

	public static final int FI_TERMINATOR_SINGLE = 0xF0;
	public static final int FI_TERMINATOR_DOUBLE = 0xFF;

	public static final int FI_BITMASK_UTF8 = 0x00;
	public static final int FI_BITMASK_LENGTH_ENCODING_8BIT = 0x08; // Length Range 9 to 264 bytes
	public static final int FI_BITMASK_LENGTH_ENCODING_32BIT = 0x0C; // Length Range 265 to 2^32 bytes

	public static final int FI_LENGTH_LOWER_BOUND_3BIT = 1;
	public static final int FI_LENGTH_LOWER_BOUND_8BIT = 9;
	public static final int FI_LENGTH_LOWER_BOUND_32BIT = 265;

	/* ASN.1 Data Tags */

	/* Primitive Types */
	// e_APPLICATION (0x40) | e_PRIMITIVE (0x00) | tag
	public static final int FI_ASN1_BOOL_FALSE = 0x40;
	public static final int FI_ASN1_BOOL_TRUE = 0x41;
	public static final int FI_ASN1_UDINT = 0x48;

	static {
		// ensure that all entries in the empty response return appropriate empty values
		EMPTY_RESPONSE = DevResponseFactory.eINSTANCE.createResponse();
		EMPTY_RESPONSE.setFblist(DevResponseFactory.eINSTANCE.createFBList());
		EMPTY_RESPONSE.setID("0"); //$NON-NLS-1$
		EMPTY_RESPONSE.setWatches(DevResponseFactory.eINSTANCE.createWatches());
	}

	private Constants() {
		// empty private constructor
	}
}
