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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Visibility;
import org.openhab.core.automation.internal.tool.ThingActionTool.InputMapping;
import org.openhab.core.automation.module.provider.AnnotationActionModuleTypeHelper;
import org.openhab.core.automation.module.provider.ModuleInformation;
import org.openhab.core.automation.module.provider.i18n.ModuleTypeI18nService;
import org.openhab.core.automation.type.ActionType;
import org.openhab.core.automation.type.Input;
import org.openhab.core.automation.util.ActionInputsHelper;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.config.core.ConfigParser;
import org.openhab.core.config.core.ConfigurableService;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingActions;
import org.openhab.core.thing.binding.ThingActionsScope;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolProvider;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ThingActionToolProvider} provides a {@link ThingActionTool} for each action of a Thing, once Thing action
 * tools are turned on in its configuration. The tools can be limited to the actions of some Things.
 * <p>
 * The tools are admin only unless the configuration lists their Things.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolProvider.class, immediate = true, configurationPid = ThingActionToolProvider.CONFIGURATION_PID, //
        property = Constants.SERVICE_PID + "=" + ThingActionToolProvider.CONFIGURATION_PID)
@ConfigurableService(category = "system", label = "Thing Action Tools", description_uri = ThingActionToolProvider.CONFIG_URI)
public class ThingActionToolProvider extends AbstractProvider<Tool> implements ToolProvider {

    static final String CONFIGURATION_PID = "org.openhab.thingactiontools";
    static final String CONFIG_URI = "system:thingactiontools";

    private final Logger logger = LoggerFactory.getLogger(ThingActionToolProvider.class);

    private final AnnotationActionModuleTypeHelper moduleTypeHelper;
    private final ActionInputsHelper actionInputsHelper;
    private final ModuleTypeI18nService moduleTypeI18nService;
    private final LocaleProvider localeProvider;

    // The tools of all Thing actions, whether they are offered or not.
    private final Map<ThingActions, List<ThingActionTool>> toolsByActions = new LinkedHashMap<>();
    private boolean enabled;
    private Set<String> thingUIDs = Set.of();
    private volatile Map<String, ThingActionTool> offeredTools = Map.of();

    @Activate
    public ThingActionToolProvider(final @Reference AnnotationActionModuleTypeHelper moduleTypeHelper,
            final @Reference ActionInputsHelper actionInputsHelper,
            final @Reference ModuleTypeI18nService moduleTypeI18nService,
            final @Reference LocaleProvider localeProvider) {
        this.moduleTypeHelper = moduleTypeHelper;
        this.actionInputsHelper = actionInputsHelper;
        this.moduleTypeI18nService = moduleTypeI18nService;
        this.localeProvider = localeProvider;
    }

    @Activate
    protected void activate(Map<String, Object> config) {
        modified(config);
    }

    @Modified
    protected synchronized void modified(Map<String, Object> config) {
        Map<String, @Nullable Object> properties = new HashMap<>(config);
        Config parsed = ConfigParser.configurationAs(properties, Config.class);
        enabled = parsed != null && parsed.enabled();
        List<String> things = parsed != null ? parsed.things() : null;
        thingUIDs = things == null ? Set.of()
                : things.stream().flatMap(entry -> Arrays.stream(entry.split(","))).map(String::trim)
                        .filter(uid -> !uid.isEmpty()).collect(Collectors.toUnmodifiableSet());
        updateOfferedTools();
    }

    @Reference(cardinality = ReferenceCardinality.MULTIPLE, policy = ReferencePolicy.DYNAMIC)
    protected void addThingActions(ThingActions actions) {
        List<ThingActionTool> tools = createTools(actions);
        synchronized (this) {
            toolsByActions.put(actions, tools);
            updateOfferedTools();
        }
    }

    protected synchronized void removeThingActions(ThingActions actions) {
        if (toolsByActions.remove(actions) != null) {
            updateOfferedTools();
        }
    }

    @Override
    public Collection<Tool> getAll() {
        return List.copyOf(offeredTools.values());
    }

    private List<ThingActionTool> createTools(ThingActions actions) {
        ThingActionsScope scope = actions.getClass().getAnnotation(ThingActionsScope.class);
        ThingHandler handler = actions.getThingHandler();
        if (scope == null || handler == null) {
            return List.of();
        }
        ThingUID thingUID = handler.getThing().getUID();
        List<ThingActionTool> tools = new ArrayList<>();
        for (ModuleInformation info : moduleTypeHelper.parseAnnotations(scope.name(), actions)) {
            if (info.getVisibility() == Visibility.HIDDEN) {
                logger.debug("Not offering hidden Thing action '{}' of '{}' as a tool", info.getUID(), thingUID);
                continue;
            }
            info.setThingUID(thingUID.getAsString());
            ActionType actionType = moduleTypeHelper.buildModuleType(info.getUID(),
                    Map.of(info.getUID(), Set.of(info)));
            if (actionType == null) {
                continue;
            }
            List<InputMapping> inputMappings = mapInputs(actionType, info, thingUID);
            if (inputMappings != null) {
                tools.add(new ThingActionTool(actions, thingUID, actionType, info.getMethod(), inputMappings,
                        moduleTypeI18nService, localeProvider, actionInputsHelper));
            }
        }
        return tools;
    }

    private @Nullable List<InputMapping> mapInputs(ActionType actionType, ModuleInformation info, ThingUID thingUID) {
        List<Input> inputs = actionType.getInputs();
        // The action handler matches parameters to inputs by position, so each parameter needs an input.
        if (inputs.size() != info.getMethod().getParameterCount()) {
            logger.debug("Not offering Thing action '{}' of '{}' as a tool, as not all of its parameters are inputs",
                    info.getUID(), thingUID);
            return null;
        }
        List<InputMapping> mappings = new ArrayList<>();
        for (Input input : inputs) {
            InputMapping mapping = ThingActionTool.mapInput(input, actionInputsHelper);
            if (mapping == null) {
                logger.debug(
                        "Not offering Thing action '{}' of '{}' as a tool, as its input '{}' has the unsupported type '{}'",
                        info.getUID(), thingUID, input.getName(), input.getType());
                return null;
            }
            mappings.add(mapping);
        }
        return mappings;
    }

    private void updateOfferedTools() {
        boolean adminOnly = thingUIDs.isEmpty();
        toolsByActions.replaceAll(
                (actions, actionTools) -> actionTools.stream().map(tool -> tool.withAdminOnly(adminOnly)).toList());

        Map<String, ThingActionTool> tools = new LinkedHashMap<>();
        if (enabled) {
            for (List<ThingActionTool> actionTools : toolsByActions.values()) {
                for (ThingActionTool tool : actionTools) {
                    if (thingUIDs.isEmpty() || thingUIDs.contains(tool.getThingUID().getAsString())) {
                        tools.putIfAbsent(tool.getUID(), tool);
                    }
                }
            }
        }
        Map<String, ThingActionTool> oldTools = offeredTools;
        offeredTools = Map.copyOf(tools);

        // Listeners are notified while holding the lock, so they get the changes in the order they were made.
        for (ThingActionTool oldTool : oldTools.values()) {
            if (!tools.containsKey(oldTool.getUID())) {
                notifyListenersAboutRemovedElement(oldTool);
            }
        }
        for (ThingActionTool tool : tools.values()) {
            ThingActionTool oldTool = oldTools.get(tool.getUID());
            if (oldTool == null) {
                notifyListenersAboutAddedElement(tool);
            } else if (!oldTool.equals(tool)) {
                notifyListenersAboutUpdatedElement(oldTool, tool);
            }
        }
    }

    /**
     * The {@link Config} record holds the configuration of the {@link ThingActionToolProvider}.
     *
     * @param enabled whether Thing actions are offered as tools
     * @param things the UIDs of the Things whose actions are offered to all users; if empty, the actions of all
     *            Things are offered to administrators only
     */
    private record Config(boolean enabled, @Nullable List<String> things) {
    }
}
