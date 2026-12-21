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

import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * A message in a conversation, as sent to a {@link ChatModel}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public sealed interface ModelMessage {

    /**
     * A message from the user.
     */
    record User(String text) implements ModelMessage {
    }

    /**
     * An answer from the model.
     */
    record Assistant(String text) implements ModelMessage {
    }

    /**
     * Tool calls requested by the model.
     */
    record ToolCalls(List<ModelToolCall> calls) implements ModelMessage {

        public ToolCalls {
            calls = List.copyOf(calls);
        }
    }

    /**
     * The result of a tool call.
     *
     * @param callId the {@link ModelToolCall#id()} of the call
     * @param name the {@link ModelToolCall#name()} of the call
     * @param content the result, or the error if the call failed
     */
    record ToolResult(String callId, String name, String content) implements ModelMessage {
    }
}
