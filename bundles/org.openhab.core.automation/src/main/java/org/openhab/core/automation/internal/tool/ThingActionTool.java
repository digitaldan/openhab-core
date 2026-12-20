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
package org.openhab.core.automation.internal.tool;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.internal.module.handler.AnnotationActionHandler;
import org.openhab.core.automation.module.provider.i18n.ModuleTypeI18nService;
import org.openhab.core.automation.type.ActionType;
import org.openhab.core.automation.type.Input;
import org.openhab.core.automation.type.ModuleType;
import org.openhab.core.automation.type.Output;
import org.openhab.core.automation.util.ActionInputsHelper;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.config.core.ConfigDescriptionParameter;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingActions;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.osgi.framework.FrameworkUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ThingActionTool} is a {@link Tool} that calls an action of a Thing, e.g. to reboot a device or to send a
 * message.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
class ThingActionTool implements Tool {

    private static final String UID_PREFIX = "thing-action:";
    private static final String TAG = "thing-action";

    // An administrator has to turn Thing action tools on, so they are not risky.
    private static final ToolEffect EFFECT = ToolEffect.CHANGE;

    private final Logger logger = LoggerFactory.getLogger(ThingActionTool.class);

    private final String uid;
    private final ThingActions actions;
    private final ThingUID thingUID;
    private final ActionType actionType;
    private final List<InputMapping> inputMappings;
    private final Set<String> tags;
    private final AnnotationActionHandler actionHandler;
    private final ModuleTypeI18nService moduleTypeI18nService;
    private final LocaleProvider localeProvider;
    private final ActionInputsHelper actionInputsHelper;
    private final boolean adminOnly;

    /**
     * Creates a tool for an action of a Thing. The tool is admin only, see {@link #withAdminOnly(boolean)}.
     *
     * @param actions the actions of the Thing
     * @param thingUID the UID of the Thing
     * @param actionType the module type of the action
     * @param method the action method
     * @param inputMappings the mappings of the action inputs, in the order of {@link ActionType#getInputs()}
     * @param moduleTypeI18nService the service that localizes the module type
     * @param localeProvider the provider of the default locale
     * @param actionInputsHelper the helper that converts input values to the Java types of the action
     */
    ThingActionTool(ThingActions actions, ThingUID thingUID, ActionType actionType, Method method,
            List<InputMapping> inputMappings, ModuleTypeI18nService moduleTypeI18nService,
            LocaleProvider localeProvider, ActionInputsHelper actionInputsHelper) {
        this.uid = UID_PREFIX + thingUID + ":" + actionType.getUID();
        this.actions = actions;
        this.thingUID = thingUID;
        this.actionType = actionType;
        this.inputMappings = List.copyOf(inputMappings);
        this.tags = Set.copyOf(List.of(TAG, thingUID.getBindingId()));
        this.moduleTypeI18nService = moduleTypeI18nService;
        this.localeProvider = localeProvider;
        this.actionInputsHelper = actionInputsHelper;
        Action action = ModuleBuilder.createAction().withId(uid).withTypeUID(actionType.getUID()).build();
        this.actionHandler = new AnnotationActionHandler(action, actionType, method, actions, actionInputsHelper);
        this.adminOnly = true;
    }

    private ThingActionTool(ThingActionTool tool, boolean adminOnly) {
        this.uid = tool.uid;
        this.actions = tool.actions;
        this.thingUID = tool.thingUID;
        this.actionType = tool.actionType;
        this.inputMappings = tool.inputMappings;
        this.tags = tool.tags;
        this.actionHandler = tool.actionHandler;
        this.moduleTypeI18nService = tool.moduleTypeI18nService;
        this.localeProvider = tool.localeProvider;
        this.actionInputsHelper = tool.actionInputsHelper;
        this.adminOnly = adminOnly;
    }

    /**
     * Returns the tool with the given admin only setting: this tool if it already has it, otherwise a copy.
     *
     * @param adminOnly whether only administrators can call the tool
     * @return the tool
     */
    ThingActionTool withAdminOnly(boolean adminOnly) {
        return adminOnly == this.adminOnly ? this : new ThingActionTool(this, adminOnly);
    }

    /**
     * Maps an action input to a tool input.
     *
     * @param input the action input
     * @param actionInputsHelper the helper that converts text to the Java type of the input
     * @return the mapping, or {@code null} if the type of the input is not supported
     */
    static @Nullable InputMapping mapInput(Input input, ActionInputsHelper actionInputsHelper) {
        ToolInputType type = switch (input.getType()) {
            case "java.lang.String" -> ToolInputType.STRING;
            case "boolean", "java.lang.Boolean" -> ToolInputType.BOOLEAN;
            case "byte", "short", "int", "long", "java.lang.Byte", "java.lang.Short", "java.lang.Integer",
                    "java.lang.Long" ->
                ToolInputType.INTEGER;
            case "float", "double", "java.lang.Float", "java.lang.Double", "java.lang.Number", "java.math.BigDecimal",
                    "org.openhab.core.library.types.DecimalType" ->
                ToolInputType.NUMBER;
            default -> null;
        };
        if (type != null) {
            return new InputMapping(type, null);
        }

        // Other types, e.g. QuantityType or dates, are passed as text if the helper can convert them.
        ConfigDescriptionParameter parameter;
        try {
            parameter = actionInputsHelper.mapActionInputToConfigDescriptionParameter(input);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String unit = parameter.getUnit();
        String format = switch (input.getType()) {
            case "java.time.LocalDate" -> "a date, e.g. 2007-12-03";
            case "java.time.LocalTime" -> "a time, e.g. 10:15:30";
            case "java.time.LocalDateTime" -> "a date and time, e.g. 2007-12-03T10:15:30";
            case "java.util.Date", "java.time.ZonedDateTime", "java.time.Instant" ->
                "a date and time, e.g. 2007-12-03T10:15:30+01:00";
            case "java.time.Duration" -> "a duration, e.g. PT15M";
            default -> unit != null && !unit.isBlank() ? "a number with a unit, e.g. 10 " + unit : null;
        };
        return new InputMapping(ToolInputType.STRING, format);
    }

    @Override
    public String getUID() {
        return uid;
    }

    /**
     * Returns the UID of the Thing the action belongs to.
     *
     * @return the Thing UID
     */
    ThingUID getThingUID() {
        return thingUID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return label(localize(locale)) + " (" + getThingLabel() + ")";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        ActionType type = localize(locale);
        String description = type.getDescription();
        if (description == null || description.isBlank()) {
            description = label(type);
        }
        return description + "\nThing: " + getThingLabel() + " (" + thingUID + ")";
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        List<Input> inputs = localize(locale).getInputs();
        List<ToolInput> toolInputs = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            Input input = inputs.get(i);
            InputMapping mapping = inputMappings.get(i);
            toolInputs.add(new ToolInput(input.getName(), mapping.type(), describe(input, mapping.format()),
                    input.isRequired()));
        }
        return toolInputs;
    }

    @Override
    public ToolEffect getEffect() {
        return EFFECT;
    }

    @Override
    public Set<String> getTags() {
        return tags;
    }

    @Override
    public boolean isAdminOnly() {
        return adminOnly;
    }

    @Override
    public String call(Map<String, Object> inputs, ToolContext context) throws ToolException {
        Map<String, Object> arguments = defaultArguments();
        List<Input> actionInputs = actionType.getInputs();
        for (int i = 0; i < actionInputs.size(); i++) {
            Input input = actionInputs.get(i);
            Object value = inputs.get(input.getName());
            if (value != null) {
                arguments.put(input.getName(), toArgument(input, inputMappings.get(i), value));
            }
        }

        Map<String, @Nullable Object> outputs;
        try {
            outputs = actionHandler.invoke(arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = Objects.requireNonNullElse(e.getCause(), e);
            logger.debug("Thing action '{}' failed", uid, cause);
            String message = cause.getMessage();
            throw new ToolException("The action failed: " + (message != null ? message : cause.getClass().getName()),
                    cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call the action method of '" + uid + "'", e);
        }
        return format(outputs);
    }

    private Map<String, Object> defaultArguments() {
        // Inputs that are not given get the default value of their annotation, or 0 or false for a primitive type.
        Map<String, Object> arguments = new HashMap<>(
                actionInputsHelper.mapSerializedInputsToActionInputs(actionType, Map.of()));
        for (Input input : actionType.getInputs()) {
            String defaultValue = input.getDefaultValue();
            if (defaultValue != null && !defaultValue.isEmpty()) {
                try {
                    arguments.put(input.getName(),
                            actionInputsHelper.mapSerializedInputToActionInput(input, defaultValue));
                } catch (IllegalArgumentException e) {
                    logger.debug("Ignoring the default value of input '{}' of '{}': {}", input.getName(), uid,
                            e.getMessage());
                }
            }
        }
        return arguments;
    }

    private Object toArgument(Input input, InputMapping mapping, Object value) throws ToolException {
        if (value instanceof BigDecimal number && "java.math.BigDecimal".equals(input.getType())) {
            return number;
        }
        String text = value instanceof BigDecimal number ? number.toPlainString() : value.toString();
        try {
            return actionInputsHelper.mapSerializedInputToActionInput(input, text);
        } catch (IllegalArgumentException e) {
            String format = mapping.format();
            throw new ToolException("Invalid value '" + text + "' for input '" + input.getName() + "'"
                    + (format != null ? ", expected " + format + "." : "."), e);
        }
    }

    private String format(Map<String, @Nullable Object> outputs) {
        Map<String, Object> values = new HashMap<>();
        outputs.forEach((name, value) -> {
            if (value != null) {
                values.put(name, value);
            }
        });
        if (values.isEmpty()) {
            return "Done.";
        }
        if (values.size() == 1) {
            return values.values().iterator().next().toString();
        }
        List<String> names = new ArrayList<>(
                actionType.getOutputs().stream().map(Output::getName).filter(values::containsKey).toList());
        values.keySet().stream().filter(name -> !names.contains(name)).sorted().forEach(names::add);
        return names.stream().map(name -> name + ": " + values.get(name)).collect(Collectors.joining("\n"));
    }

    private String describe(Input input, @Nullable String format) {
        String text = input.getDescription();
        if (text == null || text.isBlank()) {
            text = input.getLabel();
        }
        if (text == null || text.isBlank()) {
            return format != null ? format : "";
        }
        return format != null ? text + " (" + format + ")" : text;
    }

    private ActionType localize(@Nullable Locale locale) {
        ModuleType type = moduleTypeI18nService.getModuleTypePerLocale(actionType,
                locale != null ? locale : localeProvider.getLocale(), FrameworkUtil.getBundle(actions.getClass()));
        return type instanceof ActionType localized ? localized : actionType;
    }

    private String label(ActionType type) {
        String label = type.getLabel();
        return label != null && !label.isBlank() ? label : actionType.getUID();
    }

    private String getThingLabel() {
        ThingHandler thingHandler = actions.getThingHandler();
        Thing thing = thingHandler != null ? thingHandler.getThing() : null;
        String label = thing != null ? thing.getLabel() : null;
        return label != null && !label.isBlank() ? label : thingUID.toString();
    }

    /**
     * The {@link InputMapping} record describes how an action input is offered as a tool input.
     *
     * @param type the type of the tool input
     * @param format the expected text format, e.g. {@code a date, e.g. 2007-12-03}, or {@code null} if obvious
     */
    record InputMapping(ToolInputType type, @Nullable String format) {
    }
}
