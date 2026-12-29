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
package org.openhab.core.tool.standard.internal;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.RuleStatusInfo;
import org.openhab.core.automation.Visibility;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link RuleListTool} is a {@link Tool} that lists the rules for administrators.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class RuleListTool implements Tool {
    public static final String ID = "rule-list";

    static final int MAX_RESULTS = 50;

    private final RuleRegistry ruleRegistry;
    private final RuleManager ruleManager;

    @Activate
    public RuleListTool(final @Reference RuleRegistry ruleRegistry, final @Reference RuleManager ruleManager) {
        this.ruleRegistry = ruleRegistry;
        this.ruleManager = ruleManager;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "List Rules";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return "Lists the automation rules, scenes and scripts with their UID, name, tags and whether they are enabled.";
    }

    @Override
    public ToolEffect getEffect() {
        return ToolEffect.READ;
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.RULES;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(
                new ToolInput("query", ToolInputType.STRING,
                        "Only list rules with these words in their name, description, tags or UID", false),
                new ToolInput("enabled", ToolInputType.BOOLEAN,
                        "true to only list enabled rules, false to only list disabled rules", false));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        String query = params.get("query") instanceof String s ? s.trim() : "";
        Object enabled = params.get("enabled");

        List<Rule> rules = ruleRegistry.stream().filter(rule -> rule.getVisibility() != Visibility.HIDDEN)
                .filter(rule -> ToolUtil.containsWords(searchText(rule), query))
                .filter(rule -> enabled == null || enabled.equals(isEnabled(rule)))
                .sorted(Comparator.comparing(RuleListTool::name, String.CASE_INSENSITIVE_ORDER)).toList();
        if (rules.isEmpty()) {
            return "No rules found.";
        }

        StringBuilder result = new StringBuilder();
        for (Rule rule : rules.subList(0, Math.min(MAX_RESULTS, rules.size()))) {
            result.append("- ").append(rule.getUID()).append(" \"").append(name(rule)).append("\"");
            if (!rule.getTags().isEmpty()) {
                result.append(" [").append(String.join(", ", rule.getTags())).append("]");
            }
            RuleStatusInfo info = ruleManager.getStatusInfo(rule.getUID());
            if (!isEnabled(rule)) {
                result.append(": disabled");
            } else if (info != null && info.getStatus() == RuleStatus.UNINITIALIZED) {
                result.append(": enabled, but cannot run (").append(info.getStatusDetail()).append(")");
                String description = info.getDescription();
                if (description != null && !description.isBlank()) {
                    result.append(" ").append(description.trim());
                }
            } else {
                result.append(": enabled");
            }
            result.append("\n");
        }
        if (rules.size() > MAX_RESULTS) {
            result.append("(").append(rules.size() - MAX_RESULTS).append(" more, use the filters to narrow down)\n");
        }
        return result.toString().trim();
    }

    private boolean isEnabled(Rule rule) {
        return Boolean.TRUE.equals(ruleManager.isEnabled(rule.getUID()));
    }

    static String name(Rule rule) {
        return Objects.requireNonNullElse(rule.getName(), rule.getUID());
    }

    private static String searchText(Rule rule) {
        return rule.getUID() + " " + rule.getName() + " " + rule.getDescription() + " "
                + String.join(" ", rule.getTags());
    }
}
