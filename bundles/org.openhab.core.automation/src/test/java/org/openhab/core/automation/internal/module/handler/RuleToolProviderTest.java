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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.handler.TriggerHandlerCallback;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.common.registry.ProviderChangeListener;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.tool.Tool;

/**
 * Tests for {@link RuleToolProvider}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class RuleToolProviderTest {

    private final RuleRegistry ruleRegistry = mock(RuleRegistry.class);
    private final TriggerHandlerCallback callback = mock(TriggerHandlerCallback.class);
    @SuppressWarnings("unchecked")
    private final ProviderChangeListener<Tool> listener = mock(ProviderChangeListener.class);
    private final RuleToolProvider provider = new RuleToolProvider(ruleRegistry);

    @BeforeEach
    public void setUp() {
        when(ruleRegistry.get("radio")).thenReturn(RuleBuilder.create("radio").withName("Play radio").build());
        provider.addProviderChangeListener(listener);
    }

    @Test
    public void addsTheToolWhenTheTriggerIsActive() {
        ToolCallTriggerHandler handler = createHandler("radio", "tool");

        handler.setCallback(callback);

        Tool tool = addedTool();
        assertEquals("rule:radio", tool.getUID());
        assertEquals("Play radio", tool.getLabel(null));
        assertEquals(List.of(tool), List.copyOf(provider.getAll()));
    }

    @Test
    public void removesTheToolWhenTheTriggerIsDisposed() {
        ToolCallTriggerHandler handler = createHandler("radio", "tool");
        handler.setCallback(callback);
        Tool tool = addedTool();

        handler.dispose();

        verify(listener).removed(provider, tool);
        assertTrue(provider.getAll().isEmpty());
    }

    @Test
    public void createsTheToolAgainForANewTrigger() {
        ToolCallTriggerHandler oldHandler = createHandler("radio", "tool");
        oldHandler.setCallback(callback);
        oldHandler.dispose();
        when(ruleRegistry.get("radio")).thenReturn(RuleBuilder.create("radio").withName("Radio").build());

        createHandler("radio", "tool").setCallback(callback);

        ArgumentCaptor<Tool> added = ArgumentCaptor.forClass(Tool.class);
        verify(listener, times(2)).added(eq(provider), added.capture());
        assertEquals("Radio", added.getValue().getLabel(null));
        assertEquals(List.of(added.getValue()), List.copyOf(provider.getAll()));
    }

    @Test
    public void usesOnlyTheFirstToolTriggerOfARule() {
        ToolCallTriggerHandler first = createHandler("radio", "first");
        first.setCallback(callback);
        Tool tool = addedTool();
        ToolCallTriggerHandler second = createHandler("radio", "second");
        second.setCallback(callback);

        second.dispose();

        verify(listener, times(1)).added(any(), any());
        verify(listener, never()).removed(any(), any());
        assertEquals(List.of(tool), List.copyOf(provider.getAll()));
    }

    @Test
    public void addsNoToolForAnUnknownRule() {
        createHandler("unknown", "tool").setCallback(callback);

        verifyNoInteractions(listener);
        assertTrue(provider.getAll().isEmpty());
    }

    private ToolCallTriggerHandler createHandler(String ruleUID, String triggerId) {
        return new ToolCallTriggerHandler(
                ModuleBuilder.createTrigger().withId(triggerId).withTypeUID(ToolCallTriggerHandler.MODULE_TYPE_ID)
                        .withConfiguration(new Configuration(Map.of())).build(),
                ruleUID, provider);
    }

    private Tool addedTool() {
        ArgumentCaptor<Tool> added = ArgumentCaptor.forClass(Tool.class);
        verify(listener).added(eq(provider), added.capture());
        return added.getValue();
    }
}
