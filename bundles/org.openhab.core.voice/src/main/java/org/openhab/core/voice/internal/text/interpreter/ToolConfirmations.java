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
package org.openhab.core.voice.internal.text.interpreter;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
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
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationException;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;

/**
 * The {@link ToolConfirmations} keep the tool calls that wait for the user to confirm them.
 * <p>
 * When a call must be confirmed, the user is asked and the call is kept for the conversation for two minutes. It is
 * confirmed if the next request in that conversation comes from the same caller, directly follows the question and is
 * one of the words listed under {@code tool_confirm_yes} in {@code LanguageSupport}. Any other request of that caller
 * drops it. As a model and a sentence call tools with callers of different sources, each confirms only the calls it
 * asked about. If the user cannot reply, see {@link InterpreterContext#canReply()}, nothing is kept.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolConfirmations.class)
public class ToolConfirmations {

    // a dialog may take 60 seconds to speak the question and then listens for 30 seconds
    public static final Duration TIMEOUT = Duration.ofMinutes(2);
    private static final int MAX_PENDING_CALLS = 100;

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

    private final Clock clock;

    // Keyed by the conversation itself, as all unsaved conversations share the blank id.
    private final Map<Conversation, PendingCall> pendingCalls = new LinkedHashMap<>();

    @Activate
    public ToolConfirmations() {
        this(Clock.systemUTC());
    }

    public ToolConfirmations(Clock clock) {
        this.clock = clock;
    }

    /**
     * Asks the user to confirm a call and keeps the call until the next request of its caller in the conversation.
     *
     * @param conversation the conversation, in which the user can reply
     * @param call the call to confirm
     * @param label the label of the tool
     * @param locale the locale of the request
     * @return the question, which is also added to the conversation
     * @throws UnrecoverableInterpretationException if the question could not be added to the conversation
     */
    public InterpreterReply ask(Conversation conversation, Call call, String label, Locale locale)
            throws UnrecoverableInterpretationException {
        String question = question(language(locale), label, call.arguments());
        int questionId;
        try {
            questionId = conversation.addMessage(ConversationRole.OPENHAB, question);
        } catch (ConversationException e) {
            throw new UnrecoverableInterpretationException(
                    Objects.requireNonNullElse(e.getMessage(), "Unknown conversation error"), e);
        }
        synchronized (pendingCalls) {
            Instant now = clock.instant();
            pendingCalls.values().removeIf(pending -> !now.isBefore(pending.expires()));
            pendingCalls.remove(conversation);
            if (pendingCalls.size() >= MAX_PENDING_CALLS) {
                pendingCalls.remove(pendingCalls.keySet().iterator().next());
            }
            pendingCalls.put(conversation, new PendingCall(call, now.plus(TIMEOUT), questionId, question));
        }
        return InterpreterReply.question(question);
    }

    /**
     * Returns the call the caller confirmed with the last message of the conversation. A call kept for the caller is
     * dropped, whether it was confirmed or not.
     *
     * @param conversation the conversation, ending with the new user message
     * @param caller the caller of the new request
     * @param locale the locale of the request
     * @return the confirmed call, or {@code null} if no call of the caller was confirmed
     */
    public @Nullable Call takeConfirmed(Conversation conversation, ToolCaller caller, Locale locale) {
        PendingCall pending;
        synchronized (pendingCalls) {
            pending = pendingCalls.get(conversation);
            if (pending == null || !pending.call().context().caller().equals(caller)) {
                return null;
            }
            pendingCalls.remove(conversation);
        }
        if (!clock.instant().isBefore(pending.expires())) {
            return null;
        }
        List<Conversation.Message> stored = conversation.getMessages();
        if (stored.size() < 2) {
            return null;
        }
        Conversation.Message question = stored.get(stored.size() - 2);
        Conversation.Message reply = stored.getLast();
        return question.id() == pending.questionId() && question.role() == ConversationRole.OPENHAB
                && question.content().equals(pending.question()) && reply.role() == ConversationRole.USER
                && isYes(reply.content(), locale) ? pending.call() : null;
    }

    /**
     * Returns the answer for a call that must be confirmed when the user cannot reply.
     *
     * @param label the label of the tool
     * @param locale the locale of the request
     */
    public String unavailable(String label, Locale locale) {
        return language(locale).getString(CONFIRM_UNAVAILABLE).replace("<tool>", label);
    }

    private static ResourceBundle language(Locale locale) {
        return ResourceBundle.getBundle(LANGUAGE_SUPPORT, locale, LANGUAGE_SUPPORT_CONTROL);
    }

    private static boolean isYes(String text, Locale locale) {
        String reply = words(text, locale);
        return !reply.isEmpty() && Arrays.stream(language(locale).getString(CONFIRM_YES).split(","))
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

    /**
     * A call that must be confirmed.
     *
     * @param toolUid the UID of the tool
     * @param arguments the arguments of the call
     * @param context the context to make the call with, whose caller must confirm it
     */
    public record Call(String toolUid, Map<String, Object> arguments, ToolContext context) {
        public Call {
            arguments = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
        }
    }

    /**
     * A call that waits for the user to confirm it.
     *
     * @param call the call
     * @param expires the time after which the call can no longer be confirmed
     * @param questionId the id of the message that asked the user to confirm the call
     * @param question the text of that message
     */
    private record PendingCall(Call call, Instant expires, int questionId, String question) {
    }
}
