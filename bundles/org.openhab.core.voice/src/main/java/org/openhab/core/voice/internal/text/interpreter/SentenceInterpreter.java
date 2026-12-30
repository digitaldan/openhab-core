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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.Metadata;
import org.openhab.core.items.MetadataKey;
import org.openhab.core.items.MetadataRegistry;
import org.openhab.core.semantics.SemanticTags;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolExecutor.Outcome;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSentence;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.openhab.core.voice.text.HumanLanguageInterpreter;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationException;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.openhab.core.voice.text.conversation.ToolCall;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link SentenceInterpreter} calls the {@link Tool} with a sentence that matches the request, without a model.
 * See {@link Tool#getSentences} for how sentences are written.
 * <p>
 * Only the tools of the {@link InterpreterContext} are used. Sentences with a placeholder that has no input of the
 * same name, other than {@code {location}}, are skipped. Sentences with the most required words are tried first. When a
 * tool declines, the next matching sentence of another tool is tried. When no sentence matches, the request is passed
 * on to the next interpreter.
 * <p>
 * When a call must be confirmed, the user is asked, see {@link ToolConfirmations}. If the user cannot reply, see
 * {@link InterpreterContext#canReply()}, the answer says that the call must be confirmed.
 *
 * @author Dan Cunningham - Initial contribution
 */
@Component(service = HumanLanguageInterpreter.class)
@NonNullByDefault
public class SentenceInterpreter implements HumanLanguageInterpreter {

    private static final String LANGUAGE_SUPPORT = "LanguageSupport";
    /**
     * English is provided by the base bundle only. Without this control, a request for English would load the bundle
     * of the JVM default locale instead.
     */
    private static final ResourceBundle.Control LANGUAGE_SUPPORT_CONTROL = ResourceBundle.Control
            .getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);
    private static final String SYNONYMS_NAMESPACE = "synonyms";

    private static final Comparator<Candidate> MOST_SPECIFIC_FIRST = Comparator
            .comparingInt((Candidate c) -> c.sentence().getRequiredWords().size()).reversed()
            .thenComparing(Comparator.comparingInt((Candidate c) -> c.sentence().getWords().size()).reversed())
            .thenComparingInt(c -> c.sentence().getPlaceholders().size()).thenComparing(c -> c.tool().getUID())
            .thenComparing(c -> c.sentence().getText());

    private record Candidate(Tool tool, ToolSentence sentence) {
    }

    private final Logger logger = LoggerFactory.getLogger(SentenceInterpreter.class);

    private final ToolRegistry toolRegistry;
    private final ToolExecutor toolExecutor;
    private final ToolConfirmations confirmations;
    private final ItemRegistry itemRegistry;
    private final MetadataRegistry metadataRegistry;
    private final ItemPermissionResolver itemPermissionResolver;

    @Activate
    public SentenceInterpreter(final @Reference ToolRegistry toolRegistry, final @Reference ToolExecutor toolExecutor,
            final @Reference ToolConfirmations confirmations, final @Reference ItemRegistry itemRegistry,
            final @Reference MetadataRegistry metadataRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver) {
        this.toolRegistry = toolRegistry;
        this.toolExecutor = toolExecutor;
        this.confirmations = confirmations;
        this.itemRegistry = itemRegistry;
        this.metadataRegistry = metadataRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
    }

    @Override
    public String getId() {
        return "sentence";
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Sentence Interpreter";
    }

    @Override
    public String interpret(Locale locale, String text) throws InterpretationException {
        return answer(locale, text, null, ToolCaller.anonymous(ToolSource.SENTENCE, null), null, false, null).text();
    }

    @Override
    public InterpreterReply interpret(Locale locale, InterpreterContext interpreterContext)
            throws InterpretationException {
        Conversation conversation = interpreterContext.conversation();
        Conversation.Message message = conversation.getLastMessage();
        if (message == null || message.role() != ConversationRole.USER) {
            throw new InterpretationException("Last conversation message is not a user message");
        }
        ToolCaller dialogCaller = interpreterContext.caller();
        ToolCaller caller = new ToolCaller(ToolSource.SENTENCE, dialogCaller.user(), dialogCaller.roles(),
                dialogCaller.client());
        return answer(locale, message.content(), interpreterContext.locationItem(), caller, conversation,
                interpreterContext.canReply(), interpreterContext.tools());
    }

    /**
     * Makes the call the user confirmed, or else answers the request with the first matching sentence. The answer is
     * added to the conversation.
     *
     * @param canReply whether the user can reply in the conversation
     * @param selected the tools that may be used, or {@code null} for all tools the caller may use
     */
    private InterpreterReply answer(Locale locale, String text, @Nullable String speakerLocation, ToolCaller caller,
            @Nullable Conversation conversation, boolean canReply, @Nullable Collection<Tool> selected)
            throws InterpretationException {
        ResourceBundle language = ResourceBundle.getBundle(LANGUAGE_SUPPORT, locale, LANGUAGE_SUPPORT_CONTROL);
        if (conversation != null) {
            ToolConfirmations.Call confirmed = confirmations.takeConfirmed(conversation, caller, locale);
            if (confirmed != null && (selected == null
                    || selected.stream().anyMatch(tool -> tool.getUID().equals(confirmed.toolUid())))) {
                logger.debug("The call to '{}' was confirmed", confirmed.toolUid());
                Outcome outcome = toolExecutor.call(confirmed.toolUid(), new HashMap<>(confirmed.arguments()),
                        confirmed.context(), true);
                addToolCall(conversation, confirmed.toolUid(), confirmed.arguments(), outcome.text());
                if (outcome.status() == Outcome.Status.FAILED || outcome.status() == Outcome.Status.STOPPED
                        || outcome.status() == Outcome.Status.TIMED_OUT) {
                    throw new UnrecoverableInterpretationException(outcome.text());
                }
                return reply(conversation, outcome.text().isBlank() ? language.getString("ok") : outcome.text());
            }
        }

        List<Candidate> candidates = getCandidates(caller, locale, selected);
        String conversationId = conversation != null && !conversation.getId().isBlank() ? conversation.getId() : null;
        Map<String, List<String>> locationNames = candidates.stream().anyMatch(
                c -> c.sentence().getPlaceholders().contains(ToolSentence.LOCATION)) ? getLocationNames(caller)
                        : Map.of();
        Set<String> declined = new HashSet<>();
        for (Candidate candidate : candidates) {
            Tool tool = candidate.tool();
            if (declined.contains(tool.getUID())) {
                continue;
            }
            Map<String, String> values = candidate.sentence().match(text, locationNames);
            if (values == null) {
                continue;
            }
            logger.debug("'{}' matches sentence '{}' of tool '{}'", text, candidate.sentence().getText(),
                    tool.getUID());

            String spokenLocation = values.remove(ToolSentence.LOCATION);
            Map<String, Object> inputs = new LinkedHashMap<>(values);
            if (spokenLocation != null && hasInput(tool, locale, ToolSentence.LOCATION)) {
                inputs.put(ToolSentence.LOCATION, spokenLocation);
            }
            ToolContext context = new ToolContext(caller, locale,
                    spokenLocation != null ? spokenLocation : speakerLocation, conversationId, text);
            Outcome outcome = toolExecutor.call(tool.getUID(), new HashMap<>(inputs), context, false);
            switch (outcome.status()) {
                case DONE -> {
                    addToolCall(conversation, tool.getUID(), inputs, outcome.text());
                    return reply(conversation, outcome.text().isBlank() ? language.getString("ok") : outcome.text());
                }
                case FAILED, STOPPED, TIMED_OUT -> {
                    addToolCall(conversation, tool.getUID(), inputs, outcome.text());
                    throw new UnrecoverableInterpretationException(outcome.text());
                }
                case NEEDS_CONFIRMATION -> {
                    if (conversation == null || !canReply) {
                        return reply(conversation, confirmations.unavailable(outcome.text(), locale));
                    }
                    return confirmations.ask(conversation, new ToolConfirmations.Call(tool.getUID(), inputs, context),
                            outcome.text(), locale);
                }
                case DECLINED, INVALID_INPUT, NOT_FOUND -> {
                    logger.debug("Tool '{}' did not handle the request: {}", tool.getUID(), outcome.text());
                    declined.add(tool.getUID());
                }
            }
        }
        throw new InterpretationException(language.getString("sorry"));
    }

    private List<Candidate> getCandidates(ToolCaller caller, Locale locale, @Nullable Collection<Tool> selected) {
        Set<String> selectedUids = selected == null ? null
                : selected.stream().map(Tool::getUID).collect(Collectors.toSet());
        List<Candidate> candidates = new ArrayList<>();
        for (Tool tool : toolRegistry.getTools(caller, Set.of())) {
            List<String> sentences = tool.getSentences(locale);
            if (sentences.isEmpty() || (selectedUids != null && !selectedUids.contains(tool.getUID()))) {
                continue;
            }
            Set<String> inputs = tool.getInputs(locale).stream().map(ToolInput::name).collect(Collectors.toSet());
            for (String sentence : sentences) {
                ToolSentence parsed;
                try {
                    parsed = ToolSentence.parse(sentence);
                } catch (IllegalArgumentException e) {
                    logger.debug("Ignoring sentence '{}' of tool '{}': {}", sentence, tool.getUID(), e.getMessage());
                    continue;
                }
                List<String> missing = parsed.getPlaceholders().stream()
                        .filter(name -> !ToolSentence.LOCATION.equals(name) && !inputs.contains(name)).toList();
                if (missing.isEmpty()) {
                    candidates.add(new Candidate(tool, parsed));
                } else {
                    logger.debug("Ignoring sentence '{}' of tool '{}', as it has no input for {}", sentence,
                            tool.getUID(), missing);
                }
            }
        }
        candidates.sort(MOST_SPECIFIC_FIRST);
        return candidates;
    }

    private static boolean hasInput(Tool tool, Locale locale, String name) {
        return tool.getInputs(locale).stream().anyMatch(input -> input.name().equals(name));
    }

    /**
     * Returns the label and synonyms of each location Item the caller may access, by Item name.
     */
    private Map<String, List<String>> getLocationNames(ToolCaller caller) {
        Map<String, List<String>> locationNames = new LinkedHashMap<>();
        for (Item item : itemRegistry.getAll()) {
            if (SemanticTags.getLocation(item) == null || !itemPermissionResolver.isAccessible(item, caller)) {
                continue;
            }
            List<String> names = new ArrayList<>();
            String label = item.getLabel();
            if (label != null) {
                names.add(label);
            }
            Metadata synonyms = metadataRegistry.get(new MetadataKey(SYNONYMS_NAMESPACE, item.getName()));
            if (synonyms != null) {
                names.addAll(Arrays.asList(synonyms.getValue().split(",")));
            }
            locationNames.put(item.getName(), names);
        }
        return locationNames;
    }

    private static void addToolCall(@Nullable Conversation conversation, String toolUid, Map<String, Object> inputs,
            String result) throws UnrecoverableInterpretationException {
        if (conversation != null) {
            addMessage(conversation, ConversationRole.TOOL_CALL, new ToolCall(toolUid, inputs).toJson());
            addMessage(conversation, ConversationRole.TOOL_RETURN, result);
        }
    }

    private static InterpreterReply reply(@Nullable Conversation conversation, String text)
            throws UnrecoverableInterpretationException {
        if (conversation != null) {
            addMessage(conversation, ConversationRole.OPENHAB, text);
        }
        return InterpreterReply.answer(text);
    }

    private static void addMessage(Conversation conversation, ConversationRole role, String content)
            throws UnrecoverableInterpretationException {
        try {
            conversation.addMessage(role, content);
        } catch (ConversationException e) {
            String errMsg = e.getMessage();
            throw new UnrecoverableInterpretationException(errMsg != null ? errMsg : "Unknown conversation error");
        }
    }

    @Override
    public @Nullable String getGrammar(Locale locale, String format) {
        return null;
    }

    @Override
    public Set<Locale> getSupportedLocales() {
        // Sentences can be in any language
        return Set.of();
    }

    @Override
    public Set<String> getSupportedGrammarFormats() {
        return Set.of();
    }
}
