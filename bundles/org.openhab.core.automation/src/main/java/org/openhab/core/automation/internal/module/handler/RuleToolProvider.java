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

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolProvider;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link RuleToolProvider} provides a {@link Tool} for each rule with a tool trigger.
 * <p>
 * The tool is added when the rule engine activates the trigger and removed when it disposes it. So only enabled rules
 * that are ready to run have a tool, and the tool is created again when the rule is updated.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = { ToolProvider.class, RuleToolProvider.class })
public class RuleToolProvider extends AbstractProvider<Tool> implements ToolProvider {

    /** The prefix of the UIDs of rule tools, followed by the rule UID. */
    static final String UID_PREFIX = "rule:";

    private record Registration(ToolCallTriggerHandler handler, Tool tool) {
    }

    private final Logger logger = LoggerFactory.getLogger(RuleToolProvider.class);
    private final RuleRegistry ruleRegistry;
    private final Map<String, Registration> registrations = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    @Activate
    public RuleToolProvider(final @Reference RuleRegistry ruleRegistry) {
        this.ruleRegistry = ruleRegistry;
    }

    /**
     * Adds the tool of a rule.
     *
     * @param ruleUID the UID of the rule
     * @param handler the active tool trigger of the rule
     */
    void add(String ruleUID, ToolCallTriggerHandler handler) {
        Rule rule = ruleRegistry.get(ruleUID);
        if (rule == null) {
            logger.debug("Rule '{}' is not in the registry, so it has no tool", ruleUID);
            return;
        }
        Tool tool = handler.createTool(rule);
        // Keeps the added and removed notifications of a rule in order
        synchronized (lock) {
            Registration existing = registrations.putIfAbsent(ruleUID, new Registration(handler, tool));
            if (existing != null) {
                if (!existing.handler().equals(handler)) {
                    logger.warn("Rule '{}' has more than one tool trigger, only the first one is used", ruleUID);
                }
                return;
            }
            notifyListenersAboutAddedElement(tool);
        }
    }

    /**
     * Removes the tool of a rule if it belongs to the given trigger.
     *
     * @param ruleUID the UID of the rule
     * @param handler the tool trigger of the rule that is disposed
     */
    void remove(String ruleUID, ToolCallTriggerHandler handler) {
        synchronized (lock) {
            Registration registration = registrations.get(ruleUID);
            if (registration != null && registration.handler().equals(handler)) {
                registrations.remove(ruleUID);
                notifyListenersAboutRemovedElement(registration.tool());
            }
        }
    }

    @Override
    public Collection<Tool> getAll() {
        return registrations.values().stream().map(Registration::tool).toList();
    }
}
