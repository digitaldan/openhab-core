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
import org.eclipse.jdt.annotation.Nullable;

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
     *
     * @param text the answer
     * @param thinking the reasoning the model gave with this reply, or {@code null} if none; some APIs, such as
     *            DeepSeek's thinking mode, need it sent back
     */
    record Assistant(String text, @Nullable String thinking) implements ModelMessage {

        public Assistant(String text) {
            this(text, null);
        }
    }

    /**
     * The tool calls requested in one reply of the model. If the reply also had text, an {@link Assistant} message
     * with that text comes right before this one and carries the reasoning.
     *
     * @param calls the calls
     * @param thinking the reasoning the model gave with this reply, or {@code null} if none or if it is on the
     *            {@link Assistant} message before
     */
    record ToolCalls(List<ModelToolCall> calls, @Nullable String thinking) implements ModelMessage {

        public ToolCalls {
            calls = List.copyOf(calls);
        }

        public ToolCalls(List<ModelToolCall> calls) {
            this(calls, null);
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
