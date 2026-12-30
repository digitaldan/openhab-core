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
package org.openhab.core.voice.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;

/**
 * Tests for {@link ToolSelection}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolSelectionTest {

    private static final ToolCaller CALLER = ToolCaller.anonymous(ToolSource.MODEL, "kitchen-mic");

    private final ToolRegistry registry = mock(ToolRegistry.class);
    private final ToolSelection selection = new ToolSelection(registry);
    private final Tool light = tool("light");
    private final Tool radio = tool("radio");

    @BeforeEach
    public void setUp() {
        when(registry.getTools(CALLER, Set.of())).thenReturn(List.of(light, radio));
    }

    @Test
    public void emptySelectionSelectsNoTools() {
        assertEquals(List.of(), selection.select(List.of(), CALLER));
        assertEquals(List.of(), selection.select(List.of(" "), CALLER));
    }

    @Test
    public void wildcardSelectsAllToolsTheCallerMayUse() {
        assertEquals(List.of(light, radio), selection.select(List.of("radio", ToolSelection.ALL), CALLER));
    }

    @Test
    public void selectsTheGivenToolsTheCallerMayUse() {
        assertEquals(List.of(radio), selection.select(List.of(" radio", "admin-tool", "missing"), CALLER));
    }

    @Test
    public void parseSplitsCommaSeparatedUids() {
        assertEquals(List.of("light", "radio"), ToolSelection.parse(" light, ,radio "));
        assertEquals(List.of(), ToolSelection.parse(" "));
        assertEquals(List.of(ToolSelection.ALL), ToolSelection.parse(null));
    }

    private static Tool tool(String uid) {
        Tool tool = mock(Tool.class);
        when(tool.getUID()).thenReturn(uid);
        return tool;
    }
}
