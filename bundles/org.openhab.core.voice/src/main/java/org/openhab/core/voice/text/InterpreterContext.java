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
package org.openhab.core.voice.text;

import java.util.Collection;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.text.conversation.Conversation;

/**
 * Context passed to the {@link HumanLanguageInterpreter}
 * when interpreting a new input text.
 *
 * @author Miguel Álvarez Díez - Initial contribution
 * @author Dan Cunningham - Add caller
 *
 * @param conversation the conversation, ending with the new user message
 * @param tools the tools available to the interpreter
 * @param locationItem the name of the location Item the request refers to, or {@code null} if unknown
 * @param systemPrompt the system prompt for a model, or {@code null} if none
 * @param caller the caller of the request
 * @param canReply whether the user can reply to the answer in the same conversation, e.g. to confirm a tool call;
 *            {@code false} if the conversation is discarded after the request
 */
@NonNullByDefault
public record InterpreterContext(Conversation conversation, Collection<Tool> tools, @Nullable String locationItem,
        @Nullable String systemPrompt, ToolCaller caller, boolean canReply) {

    /**
     * Creates a context for a caller without an authenticated user, see {@link ToolCaller#anonymous}, who can reply
     * in the same conversation.
     */
    public InterpreterContext(Conversation conversation, Collection<Tool> tools, @Nullable String locationItem,
            @Nullable String systemPrompt) {
        this(conversation, tools, locationItem, systemPrompt, ToolCaller.anonymous(ToolSource.MODEL, null), true);
    }
}
