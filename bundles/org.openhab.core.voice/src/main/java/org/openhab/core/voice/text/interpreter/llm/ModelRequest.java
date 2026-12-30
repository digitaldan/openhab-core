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
import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * A request to a {@link ChatModel}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 *
 * @param systemPrompt the system prompt, empty if none
 * @param messages the conversation so far, oldest first
 * @param tools the tools the model may call, empty if none
 * @param locale the locale of the conversation
 */
@NonNullByDefault
public record ModelRequest(String systemPrompt, List<ModelMessage> messages, List<ModelTool> tools, Locale locale) {

    public ModelRequest {
        messages = List.copyOf(messages);
        tools = List.copyOf(tools);
    }
}
