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
package org.openhab.core.voice.internal.text;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.voice.internal.ToolSelection;
import org.openhab.core.voice.internal.VoiceConfigurationConstants;
import org.openhab.core.voice.text.HumanLanguageInterpreter;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationException;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Service for executing human language interpretation across candidate interpreters.
 * Encapsulates conversation history recording, fallback loops, and error recording.
 *
 * @author Florian Hotze - Initial contribution
 * @author Dan Cunningham - Add the caller and remove the messages of failed interpreters
 */
@Component(service = InterpretationService.class, configurationPid = VoiceConfigurationConstants.CONFIGURATION_PID)
@NonNullByDefault
public class InterpretationService {

    private final Logger logger = LoggerFactory.getLogger(InterpretationService.class);

    private final LocaleProvider localeProvider;
    private final SystemPromptEnricher systemPromptEnricher;
    private final ToolSelection toolSelection;
    private final ToolPermissions toolPermissions;

    private volatile int maxTextLength = VoiceConfigurationConstants.DEFAULT_MAX_USER_TEXT_LENGTH;

    @Activate
    public InterpretationService(final @Reference LocaleProvider localeProvider,
            final @Reference SystemPromptEnricher systemPromptEnricher, final @Reference ToolRegistry toolRegistry,
            final @Reference ToolPermissions toolPermissions, Map<String, Object> config) {
        this.localeProvider = localeProvider;
        this.systemPromptEnricher = systemPromptEnricher;
        this.toolPermissions = toolPermissions;
        this.toolSelection = new ToolSelection(toolRegistry);
        modified(config);
    }

    @Modified
    protected void modified(Map<String, Object> config) {
        maxTextLength = VoiceConfigurationConstants.getMaxUserTextLength(config);
    }

    /**
     * Checks that the text to interpret does not exceed the configured maximum length.
     *
     * @param text text to interpret
     * @throws InterpretationException if the text is too long
     */
    public void checkTextLength(String text) throws InterpretationException {
        int limit = maxTextLength;
        if (text.length() > limit) {
            throw new InterpretationException("Text exceeds the maximum length of " + limit + " characters");
        }
    }

    /**
     * Checks that the caller may use the interpreters at all.
     *
     * @param caller the caller
     * @throws InterpretationException if the caller has no access
     */
    public void checkAccess(ToolCaller caller) throws InterpretationException {
        if (!toolPermissions.hasAccess(caller)) {
            logger.debug("Refusing a request because {} has no access", caller);
            throw new InterpretationException("Access denied");
        }
    }

    /**
     * Interprets user text using the given interpreters and context.
     * <p>
     * If an interpreter fails, the messages it added to the conversation are removed before the next interpreter is
     * tried, so the conversation ends with the user message again. An interpreter that already changed something,
     * e.g. with a tool call, throws an {@link UnrecoverableInterpretationException} instead, so its messages are kept
     * and no other interpreter repeats the change.
     *
     * @param text text to interpret
     * @param interpreters candidate interpreters to try in sequence
     * @param conversation conversation for recording dialogue
     * @param toolUids the UIDs of the tools to offer, containing {@code *} for all tools the caller may use, or empty
     *            for none, see {@link ToolSelection}
     * @param locale target locale
     * @param locationItem optional location item
     * @param baseSystemPrompt optional base LLM system prompt
     * @param caller the caller, used to check the permissions of tool calls
     * @param canReply whether the user can reply to the answer in the same conversation, e.g. to confirm a tool call
     * @return the reply of the first interpreter that handled the text
     * @throws InterpretationException if the text exceeds the configured maximum length (it is then neither added to
     *             the conversation nor passed to an interpreter), or if interpretation fails
     */
    public InterpreterReply interpret(String text, List<HumanLanguageInterpreter> interpreters,
            Conversation conversation, List<String> toolUids, @Nullable Locale locale, @Nullable String locationItem,
            @Nullable String baseSystemPrompt, ToolCaller caller, boolean canReply) throws InterpretationException {
        checkTextLength(text);
        checkAccess(caller);
        int userMessageId;
        try {
            userMessageId = conversation.addMessage(ConversationRole.USER, text);
        } catch (ConversationException e) {
            String errMsg = e.getMessage();
            throw new InterpretationException(
                    errMsg != null ? errMsg : "Unknown exception adding user message to conversation");
        }

        Locale nullSafeLocale = locale != null ? locale : localeProvider.getLocale();
        List<Tool> tools = toolSelection.select(toolUids, caller);
        String systemPrompt = systemPromptEnricher.enrich(baseSystemPrompt, tools, nullSafeLocale, locationItem,
                caller);

        InterpreterContext context = new InterpreterContext(conversation, tools, locationItem, systemPrompt, caller,
                canReply);
        InterpretationException exception = null;

        for (var interpreter : interpreters) {
            if (exception != null) {
                conversation.removeSinceMessage(userMessageId + 1);
            }
            try {
                InterpreterReply reply = interpreter.interpret(nullSafeLocale, context);
                logger.debug("Interpretation result from interpreter '{}': {}", interpreter.getId(), reply);
                return reply;
            } catch (UnrecoverableInterpretationException e) {
                logger.debug("Unrecoverable interpretation exception from interpreter '{}': {}", interpreter.getId(),
                        e.getMessage());
                addErrorToConversation(conversation, e.getMessage());
                throw e;
            } catch (InterpretationException e) {
                logger.debug("Interpretation exception from interpreter '{}': {}", interpreter.getId(), e.getMessage());
                exception = e;
            }
        }

        if (exception != null) {
            addErrorToConversation(conversation, exception.getMessage());
            throw exception;
        }

        throw new InterpretationException("No human language interpreter available!");
    }

    private void addErrorToConversation(Conversation conversation, @Nullable String errorMessage) {
        try {
            conversation.addMessage(ConversationRole.OPENHAB,
                    errorMessage != null ? errorMessage : "Unknown interpreter error");
        } catch (ConversationException e) {
            logger.error("Error adding error message to conversation: {}", e.getMessage());
        }
    }
}
