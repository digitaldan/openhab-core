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
package org.openhab.core.automation.internal.module.handler;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.ModuleHandlerCallback;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleRunResult;
import org.openhab.core.automation.RuleToolCall;
import org.openhab.core.automation.Trigger;
import org.openhab.core.automation.handler.BaseTriggerModuleHandler;
import org.openhab.core.automation.internal.RuleEngineImpl;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolDeclinedException;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.ToolSentence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ToolCallTriggerHandler} makes its rule a {@link Tool}. When the tool is called, the rule runs with the
 * inputs of the call as outputs of the trigger, and its reply is returned to the caller.
 * <p>
 * The rule replies with {@link RuleToolCall#reply(String)} or by returning text from a script action. It declines the
 * call with {@link RuleToolCall#decline()}, and so do unmet conditions. The call fails if the run fails or the rule is
 * stopped before the run finishes.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolCallTriggerHandler extends BaseTriggerModuleHandler {

    public static final String MODULE_TYPE_ID = "core.ToolCallTrigger";

    static final String CFG_DESCRIPTION = "description";
    static final String CFG_INPUTS = "inputs";
    static final String CFG_SENTENCES = "sentences";
    static final String CFG_EFFECT = "effect";
    static final String CFG_ACCESS = "access";

    static final String OUT_TOOL_CALL = "toolCall";
    static final String OUT_TEXT = "text";
    static final String OUT_LOCATION = "location";

    static final String DEFAULT_REPLY = "Done.";
    // A model would otherwise tend to call the tool again, which would repeat the actions that did run.
    private static final String DO_NOT_REPEAT = " Some of its actions may already have run, so do not simply repeat the call.";

    // Scripts get ctx and ruleUID as variables, and an input with the same name would replace them.
    private static final Set<String> RESERVED_INPUT_NAMES = Set.of(OUT_TOOL_CALL, "ctx", "ruleUID");
    private static final Pattern INPUT_NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9]*");
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final String RESULT_SUFFIX = RuleEngineImpl.OUTPUT_SEPARATOR + "result";

    private final Logger logger = LoggerFactory.getLogger(ToolCallTriggerHandler.class);
    private final String ruleUID;
    private final RuleToolProvider provider;
    private final String description;
    private final List<ToolInput> inputs;
    private final List<String> sentences;
    private final ToolEffect effect;
    private final @Nullable ToolAccess access;

    /**
     * Creates the handler.
     *
     * @param module the trigger
     * @param ruleUID the UID of the rule
     * @param provider the provider to add the tool of the rule to
     * @throws IllegalArgumentException if the configuration is not valid; the rule then shows the message in its
     *             status
     */
    public ToolCallTriggerHandler(Trigger module, String ruleUID, RuleToolProvider provider) {
        super(module);
        this.ruleUID = ruleUID;
        this.provider = provider;
        Configuration config = module.getConfiguration();
        Object descriptionConfig = config.get(CFG_DESCRIPTION);
        description = descriptionConfig != null ? descriptionConfig.toString().trim() : "";
        sentences = lines(config.get(CFG_SENTENCES));
        inputs = withPlaceholderInputs(parseInputs(lines(config.get(CFG_INPUTS))), sentences);
        effect = parseEffect(config.get(CFG_EFFECT));
        access = parseAccess(config.get(CFG_ACCESS));
    }

    @Override
    public void setCallback(ModuleHandlerCallback callback) {
        super.setCallback(callback);
        provider.add(ruleUID, this);
    }

    @Override
    public void dispose() {
        provider.remove(ruleUID, this);
        super.dispose();
    }

    /**
     * Creates the tool of the rule.
     *
     * @param rule the rule of this trigger
     * @return the tool
     */
    Tool createTool(Rule rule) {
        return new RuleTool(rule);
    }

    private String call(String label, Map<String, Object> values, ToolContext context) throws ToolException {
        ModuleHandlerCallback callback = this.callback;
        if (callback == null) {
            throw new ToolDeclinedException("Rule '" + label + "' is not active.");
        }
        RuleToolCall call = new RuleToolCall(values, context.text(), context.locationItem());
        Future<RuleRunResult> run = callback.runAsyncWithResult(ruleUID, true, outputs(values, context, call));
        RuleRunResult result;
        try {
            result = run.get();
        } catch (InterruptedException e) {
            // Skips the run if it has not started yet
            run.cancel(false);
            Thread.currentThread().interrupt();
            throw new ToolException("The call to rule '" + label + "' was interrupted.", e);
        } catch (ExecutionException e) {
            throw failure(label, e.getCause());
        }

        if (result.outcome() == RuleRunResult.Outcome.FAILED) {
            throw failure(label, result.error());
        }
        if (result.outcome() == RuleRunResult.Outcome.STOPPED) {
            throw new ToolException("Rule '" + label + "' was stopped before it finished." + DO_NOT_REPEAT);
        }
        if (call.isDeclined() || result.outcome() != RuleRunResult.Outcome.COMPLETED) {
            throw new ToolDeclinedException("Rule '" + label + "' declined the request.");
        }
        return reply(call, result.context());
    }

    private Map<String, @Nullable Object> outputs(Map<String, Object> values, ToolContext context, RuleToolCall call) {
        String prefix = module.getId() + RuleEngineImpl.OUTPUT_SEPARATOR;
        Map<String, @Nullable Object> outputs = new HashMap<>();
        values.forEach((name, value) -> outputs.put(prefix + name, value));
        // An input with the same name wins
        String text = context.text();
        if (text != null) {
            outputs.putIfAbsent(prefix + OUT_TEXT, text);
        }
        String location = context.locationItem();
        if (location != null) {
            outputs.putIfAbsent(prefix + OUT_LOCATION, location);
        }
        outputs.put(prefix + OUT_TOOL_CALL, call);
        return outputs;
    }

    /**
     * Returns the reply of the rule, or else the text returned by its actions if exactly one of them returned text.
     */
    private String reply(RuleToolCall call, Map<String, @Nullable Object> context) {
        String reply = call.getReply();
        if (reply != null && !reply.isBlank()) {
            return reply;
        }
        String triggerPrefix = module.getId() + RuleEngineImpl.OUTPUT_SEPARATOR;
        List<String> texts = context.entrySet().stream()
                .filter(e -> e.getKey().endsWith(RESULT_SUFFIX) && !e.getKey().startsWith(triggerPrefix))
                .map(Map.Entry::getValue).filter(String.class::isInstance).map(String.class::cast)
                .filter(text -> !text.isBlank()).toList();
        return texts.size() == 1 ? texts.getFirst() : DEFAULT_REPLY;
    }

    private static ToolException failure(String label, @Nullable Throwable cause) {
        String message = "Rule '" + label + "' failed." + DO_NOT_REPEAT;
        return cause != null ? new ToolException(message, cause) : new ToolException(message);
    }

    private static List<String> lines(@Nullable Object config) {
        Stream<String> values;
        if (config instanceof Collection<?> collection) {
            values = collection.stream().map(String::valueOf);
        } else if (config != null) {
            values = Stream.of(config.toString());
        } else {
            values = Stream.empty();
        }
        return values.flatMap(LINE_BREAK::splitAsStream).map(String::trim).filter(line -> !line.isEmpty()).toList();
    }

    /**
     * Parses inputs written as {@code name | type | required | description}. Only the name is needed. The type
     * defaults to string and inputs are optional by default.
     */
    private static List<ToolInput> parseInputs(List<String> lines) {
        List<ToolInput> inputs = new ArrayList<>();
        for (String line : lines) {
            String[] fields = line.split("\\|", 4);
            String name = fields[0].trim();
            checkInputName(name);
            if (hasInput(inputs, name)) {
                throw new IllegalArgumentException("Input '" + name + "' is defined twice");
            }
            String type = fields.length > 1 ? fields[1].trim() : "";
            String required = fields.length > 2 ? fields[2].trim() : "";
            String inputDescription = fields.length > 3 ? fields[3].trim() : "";
            inputs.add(new ToolInput(name, parseType(name, type), inputDescription, parseRequired(name, required)));
        }
        return inputs;
    }

    private static ToolInputType parseType(String name, String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "", "string" -> ToolInputType.STRING;
            case "boolean" -> ToolInputType.BOOLEAN;
            case "number" -> ToolInputType.NUMBER;
            case "integer" -> ToolInputType.INTEGER;
            default -> throw new IllegalArgumentException(
                    "Input '" + name + "' has the unknown type '" + type + "', use boolean, string, number or integer");
        };
    }

    private static boolean parseRequired(String name, String required) {
        return switch (required.toLowerCase(Locale.ROOT)) {
            case "true", "required" -> true;
            case "", "false", "optional" -> false;
            default -> throw new IllegalArgumentException(
                    "Input '" + name + "' must be required (true) or optional (false), not '" + required + "'");
        };
    }

    /**
     * Checks the sentences and adds an optional text input for each placeholder that is not an input yet.
     * {@code {location}} is passed as the location of the call instead.
     */
    private static List<ToolInput> withPlaceholderInputs(List<ToolInput> inputs, List<String> sentences) {
        List<ToolInput> all = new ArrayList<>(inputs);
        for (String sentence : sentences) {
            ToolSentence parsed;
            try {
                parsed = ToolSentence.parse(sentence);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid sentence '" + sentence + "': " + e.getMessage(), e);
            }
            for (String name : parsed.getPlaceholders()) {
                if (!ToolSentence.LOCATION.equals(name) && !hasInput(all, name)) {
                    checkInputName(name);
                    all.add(new ToolInput(name, ToolInputType.STRING, "", false));
                }
            }
        }
        return List.copyOf(all);
    }

    private static void checkInputName(String name) {
        if (!INPUT_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "Input name '" + name + "' must be a letter followed by letters or digits");
        }
        if (RESERVED_INPUT_NAMES.contains(name)) {
            throw new IllegalArgumentException("Input name '" + name + "' is reserved");
        }
    }

    private static boolean hasInput(List<ToolInput> inputs, String name) {
        return inputs.stream().anyMatch(input -> input.name().equals(name));
    }

    private static ToolEffect parseEffect(@Nullable Object config) {
        String effect = config != null ? config.toString().trim() : "";
        if (effect.isEmpty()) {
            return ToolEffect.CHANGE;
        }
        try {
            return ToolEffect.valueOf(effect.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown effect '" + effect + "', use read, change or risky", e);
        }
    }

    private @Nullable ToolAccess parseAccess(@Nullable Object config) {
        String text = config != null ? config.toString().trim() : "";
        if (text.isEmpty()) {
            return null;
        }
        try {
            return ToolAccess.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            logger.warn("Nobody can call rule '{}' as a tool, as its access cannot be '{}'", ruleUID, text);
            return ToolAccess.OFF;
        }
    }

    /**
     * The tool of a rule. It keeps the name, description and tags the rule had when the tool was created, as the tool
     * is created again when the rule changes.
     */
    private class RuleTool implements Tool {

        private final String uid;
        private final String label;
        private final String toolDescription;
        private final Set<String> tags;

        RuleTool(Rule rule) {
            uid = RuleToolProvider.UID_PREFIX + rule.getUID();
            String name = rule.getName();
            label = name != null && !name.isBlank() ? name : rule.getUID();
            String ruleDescription = rule.getDescription();
            if (!description.isEmpty()) {
                toolDescription = description;
            } else if (ruleDescription != null && !ruleDescription.isBlank()) {
                toolDescription = ruleDescription;
            } else {
                toolDescription = label;
            }
            tags = Set.copyOf(rule.getTags());
        }

        @Override
        public String getUID() {
            return uid;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return label;
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return toolDescription;
        }

        @Override
        public List<ToolInput> getInputs(@Nullable Locale locale) {
            return inputs;
        }

        @Override
        public ToolEffect getEffect() {
            return effect;
        }

        @Override
        public Set<String> getTags() {
            return tags;
        }

        @Override
        public @Nullable String getGroup() {
            return ToolGroupRegistry.RULE_TOOLS;
        }

        @Override
        public @Nullable ToolAccess getAccess() {
            return access;
        }

        @Override
        public List<String> getSentences(@Nullable Locale locale) {
            return sentences;
        }

        @Override
        public String call(Map<String, Object> values, ToolContext context) throws ToolException {
            return ToolCallTriggerHandler.this.call(label, values, context);
        }
    }
}
