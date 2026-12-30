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

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link RuleEnableTool} is a {@link Tool} that lets administrators enable and disable a rule. It does not run
 * rules: a rule is only offered as a tool itself if it has a tool trigger.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class RuleEnableTool implements Tool {
    public static final String ID = "rule-enable";

    private final RuleRegistry ruleRegistry;
    private final RuleManager ruleManager;

    @Activate
    public RuleEnableTool(final @Reference RuleRegistry ruleRegistry, final @Reference RuleManager ruleManager) {
        this.ruleRegistry = ruleRegistry;
        this.ruleManager = ruleManager;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Enable or Disable Rule";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return "Enables or disables an automation rule. A disabled rule does not run until it is enabled again.";
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.RULES;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(
                new ToolInput("ruleUID", ToolInputType.STRING,
                        "UID of the rule, as returned by '" + RuleListTool.ID + "'", true),
                new ToolInput("enabled", ToolInputType.BOOLEAN, "true to enable the rule, false to disable it", true));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        String uid = String.valueOf(params.get("ruleUID")).trim();
        boolean enabled = Boolean.TRUE.equals(params.get("enabled"));
        Rule rule = ruleRegistry.get(uid);
        if (rule == null) {
            throw new ToolException("There is no rule with the UID '" + uid + "'");
        }
        ruleManager.setEnabled(uid, enabled);
        return (enabled ? "Enabled" : "Disabled") + " the rule \"" + RuleListTool.name(rule) + "\".";
    }
}
