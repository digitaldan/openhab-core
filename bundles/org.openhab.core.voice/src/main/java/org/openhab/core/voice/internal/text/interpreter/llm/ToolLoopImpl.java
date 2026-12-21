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
package org.openhab.core.voice.internal.text.interpreter.llm;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolExecutor.Outcome;
import org.openhab.core.tool.ToolNames;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolSchemas;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationException;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.openhab.core.voice.text.conversation.ToolCall;
import org.openhab.core.voice.text.interpreter.llm.ChatModel;
import org.openhab.core.voice.text.interpreter.llm.ChatModelException;
import org.openhab.core.voice.text.interpreter.llm.ModelMessage;
import org.openhab.core.voice.text.interpreter.llm.ModelReply;
import org.openhab.core.voice.text.interpreter.llm.ModelRequest;
import org.openhab.core.voice.text.interpreter.llm.ModelTool;
import org.openhab.core.voice.text.interpreter.llm.ModelToolCall;
import org.openhab.core.voice.text.interpreter.llm.ToolLoop;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonParseException;

/**
 * The {@link ToolLoopImpl} is the implementation of the {@link ToolLoop}.
 * <p>
 * Tools are called for a {@link ToolSource#MODEL} caller, and tools denied by {@link ToolPermissions} are not offered
 * to the model. When a call must be confirmed, the user is asked and the call is kept for the conversation for five
 * minutes. It is made if the next request in that conversation comes from the same caller, directly follows the
 * question and is one of the words listed under {@code tool_confirm_yes} in {@code LanguageSupport}. Any other request
 * drops it. If the user cannot reply, see {@link InterpreterContext#canReply()}, the answer says that the call must be
 * confirmed and nothing is kept.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolLoop.class)
public class ToolLoopImpl implements ToolLoop {

    static final Duration CONFIRMATION_TIMEOUT = Duration.ofMinutes(5);
    private static final int MAX_PENDING_CALLS = 100;
    private static final String HISTORY_CALL_ID_PREFIX = "history-";
    private static final String NOT_CONFIRMED_RESULT = "The call was not made, as the user must confirm it first.";

    private static final String LANGUAGE_SUPPORT = "LanguageSupport";
    /**
     * English is provided by the base bundle only. Without this control, a request for English would load the bundle
     * of the JVM default locale instead.
     */
    private static final ResourceBundle.Control LANGUAGE_SUPPORT_CONTROL = ResourceBundle.Control
            .getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);
    private static final String CONFIRM = "tool_confirm";
    private static final String CONFIRM_NO_INPUTS = "tool_confirm_no_inputs";
    private static final String CONFIRM_UNAVAILABLE = "tool_confirm_unavailable";
    private static final String CONFIRM_YES = "tool_confirm_yes";
    private static final Pattern NO_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private final Logger logger = LoggerFactory.getLogger(ToolLoopImpl.class);
    private final ToolExecutor executor;
    private final ToolPermissions permissions;
    private final Clock clock;

    // Keyed by the conversation itself, as all unsaved conversations share the blank id.
    private final Map<Conversation, PendingCall> pendingCalls = new LinkedHashMap<>();

    @Activate
    public ToolLoopImpl(final @Reference ToolExecutor executor, final @Reference ToolPermissions permissions) {
        this(executor, permissions, Clock.systemUTC());
    }

    ToolLoopImpl(ToolExecutor executor, ToolPermissions permissions, Clock clock) {
        this.executor = executor;
        this.permissions = permissions;
        this.clock = clock;
    }

    @Override
    public String run(ChatModel model, InterpreterContext context, Locale locale, int maxRounds)
            throws InterpretationException {
        Conversation conversation = context.conversation();
        ToolCaller requestCaller = context.caller();
        // Calls are always made for the model, so a caller created for MCP or rules cannot skip a confirmation
        ToolCaller caller = new ToolCaller(ToolSource.MODEL, requestCaller.user(), requestCaller.roles(),
                requestCaller.client());
        String conversationId = conversation.getId().isBlank() ? null : conversation.getId();
        ToolContext toolContext = new ToolContext(caller, locale, context.locationItem(), conversationId, null);
        ResourceBundle language = ResourceBundle.getBundle(LANGUAGE_SUPPORT, locale, LANGUAGE_SUPPORT_CONTROL);

        Map<String, Tool> toolsByName = new HashMap<>();
        List<ModelTool> tools = new ArrayList<>();
        for (Tool tool : context.tools()) {
            String name = ToolNames.forModel(tool.getUID());
            if (permissions.check(tool, caller) != ToolPermissions.Decision.DENY
                    && toolsByName.putIfAbsent(name, tool) == null) {
                tools.add(new ModelTool(name, tool.getDescription(locale),
                        ToolSchemas.toJsonSchema(tool.getInputs(locale))));
            }
        }

        String systemPrompt = Objects.requireNonNullElse(context.systemPrompt(), "");
        List<ModelMessage> messages = history(conversation);
        // after a tool may have changed something, a failure must not let another interpreter make the change again
        boolean changed = false;

        PendingCall pending = takePendingCall(conversation);
        if (pending != null) {
            Tool tool = toolsByName.get(ToolNames.forModel(pending.toolUid()));
            if (tool != null && tool.getUID().equals(pending.toolUid())
                    && isConfirmed(pending, conversation, caller, locale, language)) {
                logger.debug("The call to '{}' was confirmed", pending.toolUid());
                changed = callConfirmed(pending, tool, conversation, messages, toolContext);
            }
        }

        for (int round = 1; round <= maxRounds; round++) {
            ModelReply reply;
            try {
                reply = model.send(new ModelRequest(systemPrompt, messages, tools, locale));
            } catch (ChatModelException e) {
                String message = Objects.requireNonNullElse(e.getMessage(), "The model failed.");
                throw changed ? new UnrecoverableInterpretationException(message, e)
                        : new InterpretationException(message, e);
            }

            String thinking = reply.thinking();
            if (thinking != null && !thinking.isBlank()) {
                addMessage(conversation, ConversationRole.THINKING, thinking);
            }
            String text = Objects.requireNonNullElse(reply.text(), "");
            boolean lastRound = round == maxRounds;
            // tool calls are not made in the last round, as no request is left to send their results to the model
            if (reply.toolCalls().isEmpty() || (lastRound && !text.isBlank())) {
                addMessage(conversation, ConversationRole.OPENHAB, text);
                return text;
            }
            if (lastRound) {
                break;
            }
            if (!text.isBlank()) {
                addMessage(conversation, ConversationRole.OPENHAB, text);
                messages.add(new ModelMessage.Assistant(text));
            }

            messages.add(new ModelMessage.ToolCalls(reply.toolCalls()));
            for (ModelToolCall call : reply.toolCalls()) {
                Tool tool = toolsByName.get(call.name());
                if (tool == null) {
                    logger.debug("The model asked for the unknown tool '{}'", call.name());
                    messages.add(new ModelMessage.ToolResult(call.id(), call.name(),
                            "There is no tool '" + call.name() + "'."));
                    continue;
                }

                String uid = tool.getUID();
                Map<String, Object> arguments = withoutNulls(call.arguments());
                addMessage(conversation, ConversationRole.TOOL_CALL, new ToolCall(uid, arguments).toJson());
                Outcome outcome = executor.call(uid, call.arguments(), toolContext, false);
                String result = outcome.status() == Outcome.Status.NEEDS_CONFIRMATION ? NOT_CONFIRMED_RESULT
                        : outcome.text();
                addMessage(conversation, ConversationRole.TOOL_RETURN, result);
                messages.add(new ModelMessage.ToolResult(call.id(), call.name(), result));
                changed = changed || hasChanged(tool, outcome);

                if (outcome.status() == Outcome.Status.STOPPED) {
                    throw new UnrecoverableInterpretationException(outcome.text());
                }
                if (outcome.status() == Outcome.Status.NEEDS_CONFIRMATION && !context.canReply()) {
                    String answer = language.getString(CONFIRM_UNAVAILABLE).replace("<tool>", outcome.text());
                    addMessage(conversation, ConversationRole.OPENHAB, answer);
                    return answer;
                }
                if (outcome.status() == Outcome.Status.NEEDS_CONFIRMATION) {
                    String question = question(language, outcome.text(), arguments);
                    int questionId = addMessage(conversation, ConversationRole.OPENHAB, question);
                    addPendingCall(conversation, new PendingCall(uid, arguments, caller,
                            clock.instant().plus(CONFIRMATION_TIMEOUT), questionId, question));
                    return question;
                }
            }
        }
        String message = "The model did not answer after " + maxRounds + " requests.";
        throw changed ? new UnrecoverableInterpretationException(message) : new InterpretationException(message);
    }

    /**
     * Converts the conversation into model messages. Each tool call is paired with the result that follows it and
     * given an id based on its message id, so the id is the same in every request.
     * <p>
     * Thinking is not sent, as {@link ModelMessage} has no type for it and model APIs do not accept earlier reasoning
     * as plain text. Messages before the first user message, e.g. left over when the history limit cut off the start,
     * are skipped.
     */
    private List<ModelMessage> history(Conversation conversation) {
        List<Conversation.Message> stored = conversation.getMessages();
        List<ModelMessage> messages = new ArrayList<>();
        boolean started = false;
        for (int i = 0; i < stored.size(); i++) {
            Conversation.Message message = stored.get(i);
            ConversationRole role = message.role();
            started = started || role == ConversationRole.USER;
            if (!started) {
                continue;
            }
            if (role == ConversationRole.USER) {
                messages.add(new ModelMessage.User(message.content()));
            } else if (role == ConversationRole.OPENHAB) {
                messages.add(new ModelMessage.Assistant(message.content()));
            } else if (role == ConversationRole.TOOL_CALL && i + 1 < stored.size()
                    && stored.get(i + 1).role() == ConversationRole.TOOL_RETURN) {
                i++;
                addToolCall(conversation, message, stored.get(i), messages);
            }
        }
        return messages;
    }

    private void addToolCall(Conversation conversation, Conversation.Message callMessage,
            Conversation.Message resultMessage, List<ModelMessage> messages) {
        ToolCall call;
        try {
            call = ToolCall.fromJson(callMessage.content());
        } catch (JsonParseException e) {
            logger.debug("Skipping invalid tool call in conversation '{}': {}", conversation.getId(), e.getMessage());
            return;
        }
        String id = HISTORY_CALL_ID_PREFIX + callMessage.id();
        String name = ToolNames.forModel(call.tool());
        Map<String, @Nullable Object> arguments = new LinkedHashMap<>(call.params());
        messages.add(new ModelMessage.ToolCalls(List.of(new ModelToolCall(id, name, arguments, null))));
        messages.add(new ModelMessage.ToolResult(id, name, resultMessage.content()));
    }

    /**
     * Makes a confirmed call and adds it to the conversation and the model messages, as if the model had requested it.
     *
     * @return whether the tool may have changed something
     */
    private boolean callConfirmed(PendingCall pending, Tool tool, Conversation conversation,
            List<ModelMessage> messages, ToolContext toolContext) throws UnrecoverableInterpretationException {
        String uid = pending.toolUid();
        int callMessageId = addMessage(conversation, ConversationRole.TOOL_CALL,
                new ToolCall(uid, pending.arguments()).toJson());
        Outcome outcome = executor.call(uid, new HashMap<>(pending.arguments()), toolContext, true);
        addMessage(conversation, ConversationRole.TOOL_RETURN, outcome.text());

        // the same id as in the history of later requests
        String id = HISTORY_CALL_ID_PREFIX + callMessageId;
        String name = ToolNames.forModel(uid);
        messages.add(new ModelMessage.ToolCalls(
                List.of(new ModelToolCall(id, name, new LinkedHashMap<>(pending.arguments()), null))));
        messages.add(new ModelMessage.ToolResult(id, name, outcome.text()));

        if (outcome.status() == Outcome.Status.STOPPED) {
            throw new UnrecoverableInterpretationException(outcome.text());
        }
        return hasChanged(tool, outcome);
    }

    /**
     * Returns whether the user confirmed the pending call with the last message of the conversation.
     */
    private boolean isConfirmed(PendingCall pending, Conversation conversation, ToolCaller caller, Locale locale,
            ResourceBundle language) {
        if (!pending.caller().equals(caller) || !clock.instant().isBefore(pending.expires())) {
            return false;
        }
        List<Conversation.Message> stored = conversation.getMessages();
        if (stored.size() < 2) {
            return false;
        }
        Conversation.Message question = stored.get(stored.size() - 2);
        Conversation.Message reply = stored.getLast();
        return question.id() == pending.questionId() && question.role() == ConversationRole.OPENHAB
                && question.content().equals(pending.question()) && reply.role() == ConversationRole.USER
                && isYes(reply.content(), locale, language);
    }

    private static boolean isYes(String text, Locale locale, ResourceBundle language) {
        String reply = words(text, locale);
        return !reply.isEmpty() && Arrays.stream(language.getString(CONFIRM_YES).split(","))
                .map(yes -> words(yes, locale)).anyMatch(reply::equals);
    }

    private static String words(String text, Locale locale) {
        return NO_WORD.matcher(text.toLowerCase(locale)).replaceAll(" ").trim();
    }

    private static String question(ResourceBundle language, String label, Map<String, Object> arguments) {
        if (arguments.isEmpty()) {
            return language.getString(CONFIRM_NO_INPUTS).replace("<tool>", label);
        }
        String inputs = arguments.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining(", "));
        return language.getString(CONFIRM).replace("<tool>", label).replace("<inputs>", inputs);
    }

    private static boolean hasChanged(Tool tool, Outcome outcome) {
        return (outcome.status() == Outcome.Status.DONE || outcome.status() == Outcome.Status.TIMED_OUT)
                && tool.getEffect() != ToolEffect.READ;
    }

    private static int addMessage(Conversation conversation, ConversationRole role, String content)
            throws UnrecoverableInterpretationException {
        try {
            return conversation.addMessage(role, content);
        } catch (ConversationException e) {
            throw new UnrecoverableInterpretationException(
                    Objects.requireNonNullElse(e.getMessage(), "Unknown conversation error"), e);
        }
    }

    private @Nullable PendingCall takePendingCall(Conversation conversation) {
        synchronized (pendingCalls) {
            return pendingCalls.remove(conversation);
        }
    }

    private void addPendingCall(Conversation conversation, PendingCall pending) {
        synchronized (pendingCalls) {
            Instant now = clock.instant();
            pendingCalls.values().removeIf(call -> !now.isBefore(call.expires()));
            pendingCalls.remove(conversation);
            if (pendingCalls.size() >= MAX_PENDING_CALLS) {
                pendingCalls.remove(pendingCalls.keySet().iterator().next());
            }
            pendingCalls.put(conversation, pending);
        }
    }

    private static Map<String, Object> withoutNulls(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> {
            if (value != null) {
                result.put(String.valueOf(key), value);
            }
        });
        return result;
    }

    /**
     * A call that waits for the user to confirm it.
     *
     * @param toolUid the UID of the tool
     * @param arguments the arguments of the call
     * @param caller the caller of the call
     * @param expires the time after which the call can no longer be confirmed
     * @param questionId the id of the message that asked the user to confirm the call
     * @param question the text of that message
     */
    private record PendingCall(String toolUid, Map<String, Object> arguments, ToolCaller caller, Instant expires,
            int questionId, String question) {
    }
}
