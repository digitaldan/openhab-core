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
package org.openhab.core.voice.text.conversation;

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;

/**
 * A tool call, as stored in a {@link ConversationRole#TOOL_CALL} message.
 *
 * @author Florian Hotze - Initial contribution
 * @author Dan Cunningham - Replace LLMToolCall with a record
 * @since 5.4.0
 *
 * @param tool the UID of the {@link org.openhab.core.tool.Tool}
 * @param params the input values, keyed by input name
 * @param callId the id the model gave the call, or {@code null} if the call did not come from a model
 * @param providerData the data the model add-on sends back with the call, e.g. a Gemini thought signature, or
 *            {@code null} if there is none
 * @param parallel {@code true} if the model asked for this call in the same reply as the call stored before it,
 *            {@code null} otherwise
 */
@NonNullByDefault
public record ToolCall(String tool, Map<String, Object> params, @Nullable String callId, @Nullable String providerData,
        @Nullable Boolean parallel) {

    private static final Gson GSON = new Gson();

    /**
     * Creates a tool call that did not come from a model.
     *
     * @param tool the UID of the tool
     * @param params the input values, keyed by input name
     */
    public ToolCall(String tool, Map<String, Object> params) {
        this(tool, params, null, null, null);
    }

    /**
     * Creates a tool call that came from a model, as the first or only call of its reply.
     *
     * @param tool the UID of the tool
     * @param params the input values, keyed by input name
     * @param callId the id the model gave the call
     * @param providerData the data the model add-on sends back with the call, or {@code null} if there is none
     */
    public ToolCall(String tool, Map<String, Object> params, @Nullable String callId, @Nullable String providerData) {
        this(tool, params, callId, providerData, null);
    }

    /**
     * Returns whether the model asked for this call in the same reply as the call stored before it.
     *
     * @return {@code true} for the second and later calls of a reply
     */
    public boolean isParallel() {
        return Boolean.TRUE.equals(parallel);
    }

    /**
     * Serializes this tool call to JSON.
     *
     * @return the JSON
     */
    public String toJson() {
        return GSON.toJson(this);
    }

    /**
     * Deserializes a tool call from JSON.
     *
     * @param json the JSON to deserialize
     * @return the tool call
     * @throws JsonSyntaxException if {@code json} is not a valid tool call
     */
    public static ToolCall fromJson(String json) throws JsonSyntaxException {
        ToolCall call = GSON.fromJson(json, ToolCall.class);
        // Gson leaves fields missing from the JSON null, whatever their declared nullness.
        if (call == null || isMissing(call.tool()) || isMissing(call.params())) {
            throw new JsonSyntaxException("Invalid tool call: " + json);
        }
        return call;
    }

    private static boolean isMissing(@Nullable Object value) {
        return value == null;
    }
}
