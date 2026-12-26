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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolExecutor.Outcome;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.ToolNames;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolSchemas;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.internal.text.interpreter.ToolConfirmations;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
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
 * to the model. When a call must be confirmed, the user is asked, see {@link ToolConfirmations}. If the user cannot
 * reply, see {@link InterpreterContext#canReply()}, the answer says that the call must be confirmed.
 * <p>
 * Only the first {@value #MAX_CALLS_PER_REPLY} calls of a reply are made, and the model is told that the others were
 * not. A tool result of more than {@value #MAX_RESULT_LENGTH} characters is cut.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolLoop.class)
public class ToolLoopImpl implements ToolLoop {

    private static final String NOT_CONFIRMED_RESULT = "The call was not made, as the user must confirm it first.";
    private static final String QUESTION = "question";
    private static final String NO_QUESTION_RESULT = "Missing required input '" + QUESTION + "'.";
    private static final String NOT_ASKED_RESULT = "The question was not asked, as another call failed.";

    /** The most tool calls of one model reply that are made. */
    static final int MAX_CALLS_PER_REPLY = 20;

    private static final String TOO_MANY_CALLS_RESULT = "The call was not made, as more than " + MAX_CALLS_PER_REPLY
            + " calls were requested at once.";

    /** The maximum length of a tool result that is stored in the conversation and sent to the model. */
    static final int MAX_RESULT_LENGTH = 32_000;

    private static final String TRUNCATED = "\n[truncated]";
    private static final ModelTool ASK_USER_TOOL = new ModelTool(ASK_USER,
            "Asks the user a question and waits for the answer. Use it only when you cannot continue without the "
                    + "answer. Do not use it to confirm a tool call, as the user is asked for that automatically.",
            ToolSchemas.toJsonSchema(List.of(new ToolInput(QUESTION, ToolInputType.STRING,
                    "The question, with everything the user needs to know to answer it", true))));
    private static final String ASK_USER_PROMPT = "If you need an answer from the user, call the \"" + ASK_USER
            + "\" tool instead of writing the question as your reply.";
    private static final String LANGUAGE_SUPPORT = "LanguageSupport";
    private static final ResourceBundle.Control LANGUAGE_SUPPORT_CONTROL = ResourceBundle.Control
            .getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);
    private static final String MODEL_FAILED = "model_failed";
    private static final String MODEL_NO_ANSWER = "model_no_answer";

    private final Logger logger = LoggerFactory.getLogger(ToolLoopImpl.class);
    private final ToolExecutor executor;
    private final ToolPermissions permissions;
    private final ToolConfirmations confirmations;

    @Activate
    public ToolLoopImpl(final @Reference ToolExecutor executor, final @Reference ToolPermissions permissions,
            final @Reference ToolConfirmations confirmations) {
        this.executor = executor;
        this.permissions = permissions;
        this.confirmations = confirmations;
    }

    @Override
    public InterpreterReply run(ChatModel model, InterpreterContext context, Locale locale, int maxRounds)
            throws InterpretationException {
        Conversation conversation = context.conversation();
        ToolCaller requestCaller = context.caller();
        // Calls are always made for the model, so a caller created for MCP or rules cannot skip a confirmation
        ToolCaller caller = new ToolCaller(ToolSource.MODEL, requestCaller.user(), requestCaller.roles(),
                requestCaller.client());
        String conversationId = conversation.getId().isBlank() ? null : conversation.getId();
        ToolContext toolContext = new ToolContext(caller, locale, context.locationItem(), conversationId, null);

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
        // not offered on its own, as a model without tool support rejects any tool
        boolean canAsk = context.canReply() && !tools.isEmpty() && !toolsByName.containsKey(ASK_USER);
        if (canAsk) {
            tools.add(ASK_USER_TOOL);
            systemPrompt = systemPrompt.isBlank() ? ASK_USER_PROMPT : systemPrompt + "\n\n" + ASK_USER_PROMPT;
        }
        List<ModelMessage> messages = history(conversation);
        // after a tool may have changed something, a failure must not let another interpreter make the change again
        boolean changed = false;

        ToolConfirmations.Call confirmed = confirmations.takeConfirmed(conversation, caller, locale);
        if (confirmed != null) {
            Tool tool = toolsByName.get(ToolNames.forModel(confirmed.toolUid()));
            if (tool != null && tool.getUID().equals(confirmed.toolUid())) {
                logger.debug("The call to '{}' was confirmed", confirmed.toolUid());
                changed = callConfirmed(confirmed, tool, conversation, messages);
            }
        }

        for (int round = 1; round <= maxRounds; round++) {
            ModelReply reply;
            try {
                reply = model.send(new ModelRequest(systemPrompt, messages, tools, locale));
            } catch (ChatModelException e) {
                String message = Objects.requireNonNullElse(e.getMessage(), text(locale, MODEL_FAILED));
                throw changed ? new UnrecoverableInterpretationException(message, e)
                        : new InterpretationException(message, e);
            } catch (RuntimeException e) {
                // a model reports its failures with a ChatModelException, so this is a defect in the add-on
                logger.warn("The model failed unexpectedly", e);
                String message = text(locale, MODEL_FAILED);
                throw changed ? new UnrecoverableInterpretationException(message, e)
                        : new InterpretationException(message, e);
            }

            String thinking = reply.thinking();
            if (thinking != null && thinking.isBlank()) {
                thinking = null;
            }
            String text = Objects.requireNonNullElse(reply.text(), "");
            String question = canAsk ? question(reply.toolCalls()) : "";
            boolean onlyAsks = !question.isEmpty()
                    && reply.toolCalls().stream().allMatch(call -> ASK_USER.equals(call.name()));
            if (onlyAsks) {
                String textAndQuestion = join(text, question);
                addMessage(conversation, thinking, ConversationRole.OPENHAB, textAndQuestion);
                return InterpreterReply.question(textAndQuestion);
            }
            boolean lastRound = round == maxRounds;
            if (lastRound && !reply.toolCalls().isEmpty()) {
                logger.debug("Not making the calls of the last round: {}",
                        reply.toolCalls().stream().map(ModelToolCall::name).toList());
            }
            // tool calls are not made in the last round, as no request is left to send their results to the model
            if (reply.toolCalls().isEmpty() || (lastRound && !text.isBlank() && question.isEmpty())) {
                addMessage(conversation, thinking, ConversationRole.OPENHAB, text);
                return InterpreterReply.answer(text);
            }
            if (lastRound) {
                break;
            }
            // some models also write the question as text
            if (!text.isBlank() && !text.trim().equals(question)) {
                addMessage(conversation, thinking, ConversationRole.OPENHAB, text);
                messages.add(new ModelMessage.Assistant(text, thinking));
                thinking = null;
            }

            messages.add(new ModelMessage.ToolCalls(reply.toolCalls(), thinking));
            boolean stored = false;
            boolean failed = false;
            int calls = 0;
            for (ModelToolCall call : reply.toolCalls()) {
                if (++calls > MAX_CALLS_PER_REPLY) {
                    // model APIs reject a request in which a call has no result
                    messages.add(new ModelMessage.ToolResult(call.id(), call.name(), TOO_MANY_CALLS_RESULT));
                    failed = true;
                    continue;
                }
                if (canAsk && ASK_USER.equals(call.name())) {
                    messages.add(new ModelMessage.ToolResult(call.id(), call.name(),
                            question(List.of(call)).isEmpty() ? NO_QUESTION_RESULT : NOT_ASKED_RESULT));
                    continue;
                }
                Tool tool = toolsByName.get(call.name());
                if (tool == null) {
                    logger.debug("The model asked for the unknown tool '{}'", call.name());
                    messages.add(new ModelMessage.ToolResult(call.id(), call.name(),
                            "There is no tool '" + call.name() + "'."));
                    failed = true;
                    continue;
                }

                String uid = tool.getUID();
                Map<String, Object> arguments = withoutNulls(call.arguments());
                addMessage(conversation, thinking, ConversationRole.TOOL_CALL,
                        new ToolCall(uid, arguments, call.id(), call.providerData(), stored ? Boolean.TRUE : null)
                                .toJson());
                stored = true;
                thinking = null;
                Outcome outcome = executor.call(uid, call.arguments(), toolContext, false);
                String result = outcome.status() == Outcome.Status.NEEDS_CONFIRMATION ? NOT_CONFIRMED_RESULT
                        : shorten(outcome.text());
                addMessage(conversation, ConversationRole.TOOL_RETURN, result);
                messages.add(new ModelMessage.ToolResult(call.id(), call.name(), result));
                changed = changed || hasChanged(tool, outcome);
                failed = failed || outcome.status() != Outcome.Status.DONE;

                if (outcome.status() == Outcome.Status.STOPPED) {
                    throw new UnrecoverableInterpretationException(result);
                }
                if (outcome.status() == Outcome.Status.NEEDS_CONFIRMATION && !context.canReply()) {
                    String answer = confirmations.unavailable(outcome.text(), locale);
                    addMessage(conversation, ConversationRole.OPENHAB, answer);
                    return InterpreterReply.answer(join(text, answer));
                }
                if (outcome.status() == Outcome.Status.NEEDS_CONFIRMATION) {
                    InterpreterReply confirmation = confirmations.ask(conversation,
                            new ToolConfirmations.Call(uid, arguments, toolContext), outcome.text(), locale);
                    return InterpreterReply.question(join(text, confirmation.text()));
                }
            }
            // the model must see a failed call first, as the user would not learn about it from the question
            if (!question.isEmpty() && !failed) {
                addMessage(conversation, ConversationRole.OPENHAB, question);
                return InterpreterReply.question(join(text, question));
            }
        }
        String message = text(locale, MODEL_NO_ANSWER).replace("<requests>", String.valueOf(maxRounds));
        throw changed ? new UnrecoverableInterpretationException(message) : new InterpretationException(message);
    }

    /**
     * Returns the questions the model asks the user with the calls, or an empty string if none.
     */
    private static String question(List<ModelToolCall> calls) {
        return calls.stream().filter(call -> ASK_USER.equals(call.name())).map(call -> call.arguments().get(QUESTION))
                .filter(Objects::nonNull).map(question -> String.valueOf(question).trim())
                .filter(question -> !question.isEmpty()).collect(Collectors.joining(" "));
    }

    /**
     * Adds a question or answer to the text the model sent with its calls, unless the text already ends with it.
     */
    private static String join(String text, String addition) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return addition;
        }
        return trimmed.endsWith(addition) ? trimmed : trimmed + "\n\n" + addition;
    }

    /**
     * Converts the conversation into model messages. The calls of one reply are sent as one
     * {@link ModelMessage.ToolCalls}
     * message followed by their results, and keep the ids and provider data the model gave them. A call that did not
     * come from a model gets an id based on its message id, so the id is the same in every request. Stored reasoning
     * goes with the answer or tool calls that follow it.
     * <p>
     * Messages before the first user message, e.g. left over when the history limit cut off the start, are skipped,
     * and so are calls without a result.
     */
    private List<ModelMessage> history(Conversation conversation) {
        List<Conversation.Message> stored = conversation.getMessages();
        List<ModelMessage> messages = new ArrayList<>();
        boolean started = false;
        String thinking = null;
        for (int i = 0; i < stored.size(); i++) {
            Conversation.Message message = stored.get(i);
            ConversationRole role = message.role();
            started = started || role == ConversationRole.USER;
            if (!started) {
                continue;
            }
            if (role == ConversationRole.USER) {
                messages.add(new ModelMessage.User(message.content()));
                thinking = null;
            } else if (role == ConversationRole.THINKING) {
                thinking = message.content();
            } else if (role == ConversationRole.OPENHAB) {
                messages.add(new ModelMessage.Assistant(message.content(), thinking));
                thinking = null;
            } else if (role == ConversationRole.TOOL_CALL) {
                i = addToolCalls(conversation, stored, i, thinking, messages);
                thinking = null;
            }
        }
        return messages;
    }

    /**
     * Adds the tool call at {@code index} and the calls of the same reply after it, each with its result.
     *
     * @return the index of the last stored message used
     */
    private int addToolCalls(Conversation conversation, List<Conversation.Message> stored, int index,
            @Nullable String thinking, List<ModelMessage> messages) {
        List<ModelToolCall> calls = new ArrayList<>();
        List<ModelMessage> results = new ArrayList<>();
        int i = index;
        while (i + 1 < stored.size() && stored.get(i).role() == ConversationRole.TOOL_CALL
                && stored.get(i + 1).role() == ConversationRole.TOOL_RETURN) {
            Conversation.Message callMessage = stored.get(i);
            ToolCall call;
            try {
                call = ToolCall.fromJson(callMessage.content());
            } catch (JsonParseException e) {
                logger.debug("Skipping invalid tool call in conversation '{}': {}", conversation.getId(),
                        e.getMessage());
                i += 2;
                continue;
            }
            if (!calls.isEmpty() && !call.isParallel()) {
                break;
            }
            String id = Objects.requireNonNullElse(call.callId(), historyCallId(callMessage.id()));
            String name = ToolNames.forModel(call.tool());
            calls.add(new ModelToolCall(id, name, new LinkedHashMap<>(call.params()), call.providerData()));
            results.add(new ModelMessage.ToolResult(id, name, shorten(stored.get(i + 1).content())));
            i += 2;
        }
        if (!calls.isEmpty()) {
            messages.add(new ModelMessage.ToolCalls(calls, thinking));
            messages.addAll(results);
        }
        return Math.max(index, i - 1);
    }

    // Nine letters and digits, the strictest id format a model API is known to require (Mistral).
    private static String historyCallId(int messageId) {
        String digits = Integer.toString(messageId, Character.MAX_RADIX);
        return "h" + "0".repeat(Math.max(0, 8 - digits.length())) + digits;
    }

    /**
     * Makes a confirmed call and adds it to the conversation and the model messages, as if the model had requested it.
     *
     * @return whether the tool may have changed something
     */
    private boolean callConfirmed(ToolConfirmations.Call confirmed, Tool tool, Conversation conversation,
            List<ModelMessage> messages) throws UnrecoverableInterpretationException {
        String uid = confirmed.toolUid();
        int callMessageId = addMessage(conversation, ConversationRole.TOOL_CALL,
                new ToolCall(uid, confirmed.arguments()).toJson());
        Outcome outcome = executor.call(uid, new HashMap<>(confirmed.arguments()), confirmed.context(), true);
        String result = shorten(outcome.text());
        addMessage(conversation, ConversationRole.TOOL_RETURN, result);

        // the same id as in the history of later requests
        String id = historyCallId(callMessageId);
        String name = ToolNames.forModel(uid);
        messages.add(new ModelMessage.ToolCalls(
                List.of(new ModelToolCall(id, name, new LinkedHashMap<>(confirmed.arguments()), null))));
        messages.add(new ModelMessage.ToolResult(id, name, result));

        if (outcome.status() == Outcome.Status.STOPPED) {
            throw new UnrecoverableInterpretationException(result);
        }
        return hasChanged(tool, outcome);
    }

    /**
     * Cuts a tool result that is longer than {@value #MAX_RESULT_LENGTH} characters and marks it as cut.
     */
    private static String shorten(String result) {
        if (result.length() <= MAX_RESULT_LENGTH) {
            return result;
        }
        int end = Character.isHighSurrogate(result.charAt(MAX_RESULT_LENGTH - 1)) ? MAX_RESULT_LENGTH - 1
                : MAX_RESULT_LENGTH;
        return result.substring(0, end) + TRUNCATED;
    }

    private static String text(Locale locale, String key) {
        return ResourceBundle.getBundle(LANGUAGE_SUPPORT, locale, LANGUAGE_SUPPORT_CONTROL).getString(key);
    }

    private static boolean hasChanged(Tool tool, Outcome outcome) {
        return tool.getEffect() != ToolEffect.READ && switch (outcome.status()) {
            // a failed call may have done a part of its work
            case DONE, FAILED, TIMED_OUT, STOPPED -> true;
            case INVALID_INPUT, DECLINED, NEEDS_CONFIRMATION, NOT_FOUND -> false;
        };
    }

    /**
     * Adds a message of a model reply, after the thinking that led to it. Thinking is not added on its own, as
     * {@link #history} would send it with a later reply.
     */
    private static void addMessage(Conversation conversation, @Nullable String thinking, ConversationRole role,
            String content) throws UnrecoverableInterpretationException {
        if (thinking != null) {
            addMessage(conversation, ConversationRole.THINKING, thinking);
        }
        addMessage(conversation, role, content);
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

    private static Map<String, Object> withoutNulls(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> {
            if (value != null) {
                result.put(String.valueOf(key), value);
            }
        });
        return result;
    }
}
