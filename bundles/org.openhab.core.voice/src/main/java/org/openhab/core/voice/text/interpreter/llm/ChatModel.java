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

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * The {@link ChatModel} interface is implemented by model add-ons, e.g. for OpenAI or Gemini, and passed to the
 * {@link ToolLoop}. The tool loop handles tool calls, permission checks and the conversation.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public interface ChatModel {

    /**
     * Sends a request to the model and returns its reply. Implementations must not call tools themselves.
     *
     * @param request the request
     * @return the reply, containing an answer, tool calls or both
     * @throws ChatModelException if the model cannot be reached or returns an error
     */
    ModelReply send(ModelRequest request) throws ChatModelException;
}
