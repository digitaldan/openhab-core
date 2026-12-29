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
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingRegistry;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.i18n.ThingStatusInfoI18nLocalizationService;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolSource;

/**
 * Test class for {@link ThingStatusTool}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ThingStatusToolTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);

    private final List<Thing> things = new ArrayList<>();
    private @NonNullByDefault({}) ThingStatusTool tool;

    @BeforeEach
    public void setUp() {
        ThingRegistry thingRegistry = mock(ThingRegistry.class);
        when(thingRegistry.getAll()).thenReturn(things);
        when(thingRegistry.stream()).thenAnswer(invocation -> things.stream());
        ThingStatusInfoI18nLocalizationService localizationService = mock(ThingStatusInfoI18nLocalizationService.class);
        when(localizationService.getLocalizedThingStatusInfo(any(), any()))
                .thenAnswer(invocation -> invocation.<Thing> getArgument(0).getStatusInfo());
        tool = new ThingStatusTool(thingRegistry, localizationService);
    }

    @Test
    public void toolBelongsToTheModel() {
        assertEquals(ToolGroupRegistry.MODEL, tool.getGroup());
    }

    @Test
    public void listsProblemsOnlyByDefault() throws ToolException {
        add("hue:lamp:a", "Lamp", ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_OFFLINE, null);
        add("hue:bridge:b", "Bridge", ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR, "No route to host");
        add("mqtt:topic:c", "Plug", ThingStatus.ONLINE, ThingStatusDetail.NONE, null);
        add("mqtt:topic:d", "Old Plug", ThingStatus.UNINITIALIZED, ThingStatusDetail.DISABLED, null);

        assertEquals("""
                All Things: 1 UNINITIALIZED, 1 ONLINE, 2 OFFLINE
                - hue:bridge:b "Bridge": OFFLINE (COMMUNICATION_ERROR) No route to host
                - hue:lamp:a "Lamp": OFFLINE (BRIDGE_OFFLINE)""", tool.call(Map.of(), CONTEXT));
    }

    @Test
    public void queryAndStatusFilter() throws ToolException {
        add("hue:lamp:a", "Lamp", ThingStatus.ONLINE, ThingStatusDetail.NONE, null);
        add("mqtt:topic:b", "Plug", ThingStatus.ONLINE, ThingStatusDetail.NONE, null);

        assertEquals("All Things: 2 ONLINE\n- hue:lamp:a \"Lamp\": ONLINE",
                tool.call(Map.of("query", "HUE lamp"), CONTEXT));
        assertEquals("All Things: 2 ONLINE\nNo Thing has a problem.", tool.call(Map.of(), CONTEXT));
        assertEquals("All Things: 2 ONLINE\nNo Things found with the given filters.",
                tool.call(Map.of("query", "hue", "status", "OFFLINE"), CONTEXT));
        assertEquals(3, tool.call(Map.of("status", "ONLINE"), CONTEXT).lines().count());
    }

    private void add(String uid, String label, ThingStatus status, ThingStatusDetail detail,
            @Nullable String description) {
        Thing thing = mock(Thing.class);
        when(thing.getUID()).thenReturn(new ThingUID(uid));
        when(thing.getLabel()).thenReturn(label);
        when(thing.getStatus()).thenReturn(status);
        when(thing.getStatusInfo()).thenReturn(new ThingStatusInfo(status, detail, description));
        things.add(thing);
    }
}
