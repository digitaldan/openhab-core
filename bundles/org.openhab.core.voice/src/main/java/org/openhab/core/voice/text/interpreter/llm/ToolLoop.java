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

import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;

/**
 * The {@link ToolLoop} answers a request using a {@link ChatModel} and calls the tools requested by the model. It is
 * used by model add-ons in their {@link org.openhab.core.voice.text.HumanLanguageInterpreter}.
 * <p>
 * In each round, the conversation and the tools are sent to the model. Tools are called through the
 * {@link org.openhab.core.tool.ToolExecutor}, and each call and its result are added to the conversation. The loop ends
 * when the model replies without tool calls. The number of calls made for one reply is limited, and the model is told
 * which calls were not made. Long results are cut.
 * <p>
 * If a call must be confirmed by the user, the loop asks the user and ends. If the next message of the same caller in
 * the conversation answers that question with a localized "yes", the loop makes the call and the model words the
 * answer. Any other message cancels the call. If the user cannot reply in the same conversation, see
 * {@link InterpreterContext#canReply()}, the call is not made and the answer says that it must be confirmed.
 * <p>
 * If the user can reply and there are tools to offer, the model is also offered the tool {@value #ASK_USER} to ask the
 * user a question. Other calls of the same reply are made first. If one of them fails, the model gets its result and
 * the question is not asked. Otherwise the loop ends with the question, and the model gets the answer with the next
 * message.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public interface ToolLoop {

    /**
     * The name of the tool that a model calls to ask the user a question.
     */
    String ASK_USER = "ask_user";

    /**
     * Answers the last user message in the conversation.
     *
     * @param model the model
     * @param context the interpreter context
     * @param locale the locale of the request
     * @param maxRounds the maximum number of requests to the model
     * @return the answer or a question to the user, with the text the model sent along with the question. Both are also
     *         added to the conversation.
     * @throws UnrecoverableInterpretationException if a tool call failed and the conversation should end, if the
     *             conversation could not be updated, or if the model failed or {@code maxRounds} was reached after a
     *             tool may have changed something, so no other interpreter repeats the change
     * @throws InterpretationException if the model failed or {@code maxRounds} was reached before a tool may
     *             have changed something, so the next interpreter can try
     */
    InterpreterReply run(ChatModel model, InterpreterContext context, Locale locale, int maxRounds)
            throws InterpretationException;
}
