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
 * The reply of a {@link ChatModel}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 *
 * @param text the answer for the user, or {@code null} if the model only requested tool calls
 * @param toolCalls the requested tool calls, empty if none
 * @param thinking the reasoning returned by the model, or {@code null} if none; it is kept in the conversation but
 *            never used as the answer
 */
@NonNullByDefault
public record ModelReply(@Nullable String text, List<ModelToolCall> toolCalls, @Nullable String thinking) {

    public ModelReply {
        toolCalls = List.copyOf(toolCalls);
    }
}
