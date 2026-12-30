/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.core.voice.text.interpreter.llm;

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * A tool as offered to a model. It is created by the {@link ToolLoop} from a {@link org.openhab.core.tool.Tool},
 * except for {@link ToolLoop#ASK_USER}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 *
 * @param name the tool name, containing only letters, digits, {@code _} and {@code -}, see
 *            {@link org.openhab.core.tool.ToolNames}
 * @param description the tool description
 * @param inputSchema the inputs as a JSON Schema object, see {@link org.openhab.core.tool.ToolSchemas}
 */
@NonNullByDefault
public record ModelTool(String name, String description, Map<String, Object> inputSchema) {
}
