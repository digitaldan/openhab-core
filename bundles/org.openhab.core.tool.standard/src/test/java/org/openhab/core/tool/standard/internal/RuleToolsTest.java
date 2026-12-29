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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.RuleStatusDetail;
import org.openhab.core.automation.RuleStatusInfo;
import org.openhab.core.automation.Visibility;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolSource;

/**
 * Test class for {@link RuleListTool} and {@link RuleEnableTool}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class RuleToolsTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);

    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final RuleManager ruleManager = mock(RuleManager.class);

    private @NonNullByDefault({}) RuleListTool listTool;
    private @NonNullByDefault({}) RuleEnableTool enableTool;

    @BeforeEach
    public void setUp() {
        RuleRegistry ruleRegistry = mock(RuleRegistry.class);
        SchedulesTest.mockRules(ruleRegistry, rules);
        listTool = new RuleListTool(ruleRegistry, ruleManager);
        enableTool = new RuleEnableTool(ruleRegistry, ruleManager);

        add(RuleBuilder.create("a").withName("Porch light").withTags("Lights").build(), true,
                new RuleStatusInfo(RuleStatus.IDLE));
        add(RuleBuilder.create("b").withName("Alarm").build(), false,
                new RuleStatusInfo(RuleStatus.UNINITIALIZED, RuleStatusDetail.DISABLED));
        add(RuleBuilder.create("c").withName("Broken").build(), true, new RuleStatusInfo(RuleStatus.UNINITIALIZED,
                RuleStatusDetail.HANDLER_MISSING_ERROR, "Missing handler"));
        add(RuleBuilder.create("d").withName("Hidden").withVisibility(Visibility.HIDDEN).build(), true,
                new RuleStatusInfo(RuleStatus.IDLE));
    }

    @Test
    public void toolsBelongToTheRules() {
        assertEquals(ToolGroupRegistry.RULES, listTool.getGroup());
        assertEquals(ToolGroupRegistry.RULES, enableTool.getGroup());
    }

    @Test
    public void listsRules() throws ToolException {
        assertEquals("""
                - b "Alarm": disabled
                - c "Broken": enabled, but cannot run (HANDLER_MISSING_ERROR) Missing handler
                - a "Porch light" [Lights]: enabled""", listTool.call(Map.of(), CONTEXT));
        assertEquals("- b \"Alarm\": disabled", listTool.call(Map.of("enabled", false), CONTEXT));
        assertEquals("- a \"Porch light\" [Lights]: enabled", listTool.call(Map.of("query", "light PORCH"), CONTEXT));
        assertEquals("No rules found.", listTool.call(Map.of("query", "garage"), CONTEXT));
    }

    @Test
    public void enablesAndDisablesRule() throws ToolException {
        assertEquals("Disabled the rule \"Porch light\".",
                enableTool.call(Map.of("ruleUID", "a", "enabled", false), CONTEXT));
        verify(ruleManager).setEnabled("a", false);
        assertEquals("Enabled the rule \"Alarm\".", enableTool.call(Map.of("ruleUID", "b", "enabled", true), CONTEXT));
        verify(ruleManager).setEnabled("b", true);
    }

    @Test
    public void unknownRuleFails() {
        assertThrows(ToolException.class, () -> enableTool.call(Map.of("ruleUID", "x", "enabled", true), CONTEXT));
        verify(ruleManager, never()).setEnabled(any(), anyBoolean());
    }

    private void add(Rule rule, boolean enabled, RuleStatusInfo info) {
        rules.put(rule.getUID(), rule);
        when(ruleManager.isEnabled(rule.getUID())).thenReturn(enabled);
        when(ruleManager.getStatusInfo(rule.getUID())).thenReturn(info);
    }
}
