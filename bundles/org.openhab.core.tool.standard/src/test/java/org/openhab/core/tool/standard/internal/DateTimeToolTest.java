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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolSource;

/**
 * Test class for {@link DateTimeTool}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class DateTimeToolTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);
    private final TimeZoneProvider timeZoneProvider = mock(TimeZoneProvider.class);

    private @NonNullByDefault({}) DateTimeTool tool;

    @BeforeEach
    public void setUp() {
        when(timeZoneProvider.getTimeZone()).thenReturn(ZoneId.of("UTC"));

        tool = new DateTimeTool(timeZoneProvider);
    }

    @Test
    public void getUIDReturnsCorrectId() {
        assertEquals(DateTimeTool.ID, tool.getUID());
    }

    @Test
    public void toolBelongsToGeneralInformation() {
        assertEquals(ToolGroupRegistry.GENERAL, tool.getGroup());
    }

    @Test
    public void testCall() throws ToolException {
        String result = tool.call(Map.of(), CONTEXT);
        assertNotNull(result);
        assertFalse(result.isEmpty());
    }
}
