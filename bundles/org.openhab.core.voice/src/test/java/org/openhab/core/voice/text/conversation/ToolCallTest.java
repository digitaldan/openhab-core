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
package org.openhab.core.voice.text.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.google.gson.JsonSyntaxException;

/**
 * Tests for {@link ToolCall}.
 *
 * @author Florian Hotze - Initial contribution
 * @author Dan Cunningham - Test the ToolCall record
 */
@NonNullByDefault
public class ToolCallTest {

    private static Stream<Arguments> provideToolCallScenarios() {
        return Stream.of(Arguments.of("No Parameters", Map.of()),
                Arguments.of("Single Parameter", Map.of("param1", "value1")),
                Arguments.of("Multiple Parameters", Map.of("p1", "v1", "p2", 42.0)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("provideToolCallScenarios")
    public void testRoundTrip(String description, Map<String, Object> params) {
        ToolCall call = new ToolCall("sample-tool", params);

        assertEquals(call, ToolCall.fromJson(call.toJson()));
    }

    @Test
    public void testReadsStoredFormat() {
        ToolCall call = ToolCall.fromJson("{\"tool\":\"item-send-command\",\"params\":{\"itemName\":\"Light\"}}");

        assertEquals(new ToolCall("item-send-command", Map.of("itemName", "Light")), call);
    }

    @Test
    public void testRoundTripWithModelData() {
        ToolCall call = new ToolCall("sample-tool", Map.of("p1", "v1"), "call_1", "signature");

        assertEquals(call, ToolCall.fromJson(call.toJson()));
    }

    @Test
    public void testWritesNoModelDataWhenThereIsNone() {
        assertEquals("{\"tool\":\"sample-tool\",\"params\":{}}", new ToolCall("sample-tool", Map.of()).toJson());
    }

    @Test
    public void testFromJsonWithNullString() {
        assertThrows(JsonSyntaxException.class, () -> ToolCall.fromJson("null"));
    }

    @Test
    public void testFromJsonWithMissingTool() {
        assertThrows(JsonSyntaxException.class, () -> ToolCall.fromJson("{\"params\":{}}"));
    }
}
