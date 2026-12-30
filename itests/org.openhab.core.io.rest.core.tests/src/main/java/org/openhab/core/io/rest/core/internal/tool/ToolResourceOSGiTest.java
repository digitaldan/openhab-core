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
package org.openhab.core.io.rest.core.internal.tool;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.io.rest.RESTResource;
import org.openhab.core.test.java.JavaOSGiTest;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import jakarta.ws.rs.core.Response;

/**
 * Tests the {@link ToolResource} with the groups of openHAB itself and the group for the tools of a bundle.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolResourceOSGiTest extends JavaOSGiTest {

    // The tests run in a fragment of this bundle.
    private static final String BUNDLE = "org.openhab.core.io.rest.core";
    private static final String BUNDLE_GROUP = "bundle." + BUNDLE;

    private @NonNullByDefault({}) ToolResource resource;

    @BeforeEach
    public void setUp() {
        registerVolatileStorageService();
        resource = getService(RESTResource.class, ToolResource.class);
        assertNotNull(resource);
    }

    @Test
    public void accessOfAGroupIsSetAndReset() throws IOException {
        assertGroup(ToolGroupRegistry.MODEL, "OFF", true);
        assertEquals(400, status(resource.setToolGroupAccess(ToolGroupRegistry.MODEL, "USERS")));
        assertGroup(ToolGroupRegistry.MODEL, "OFF", true);

        assertEquals(200, status(resource.setToolGroupAccess(ToolGroupRegistry.MODEL, "ADMINISTRATORS")));
        assertGroup(ToolGroupRegistry.MODEL, "ADMINISTRATORS", true);

        assertEquals(200, status(resource.resetToolGroupAccess(ToolGroupRegistry.MODEL)));
        assertGroup(ToolGroupRegistry.MODEL, "OFF", true);
    }

    @Test
    public void groupOfABundleIsListedWhileItHasTools() throws IOException {
        assertFalse(getGroups().containsKey(BUNDLE_GROUP));
        assertEquals(404, status(resource.setToolGroupAccess(BUNDLE_GROUP, "USERS")));

        TestTool tool = new TestTool();
        registerService(tool, Tool.class.getName());
        try {
            assertGroup(BUNDLE_GROUP, "OFF", false);
            JsonObject group = Objects.requireNonNull(getGroups().get(BUNDLE_GROUP));
            assertEquals(BUNDLE, group.get("section").getAsString());
            assertEquals("test-tool", group.getAsJsonArray("tools").get(0).getAsJsonObject().get("uid").getAsString());

            assertEquals(200, status(resource.setToolGroupAccess(BUNDLE_GROUP, "USERS")));
            assertGroup(BUNDLE_GROUP, "USERS", false);
            assertEquals(200, status(resource.resetToolGroupAccess(BUNDLE_GROUP)));
            assertGroup(BUNDLE_GROUP, "OFF", false);
        } finally {
            unregisterService(tool);
        }
        assertFalse(getGroups().containsKey(BUNDLE_GROUP));
    }

    private void assertGroup(String uid, String access, boolean administratorsOnly) throws IOException {
        JsonObject group = Objects.requireNonNull(getGroups().get(uid));
        assertEquals(access, group.get("access").getAsString());
        assertEquals("OFF", group.get("defaultAccess").getAsString());
        assertEquals(administratorsOnly, group.get("administratorsOnly").getAsBoolean());
    }

    private Map<String, JsonObject> getGroups() throws IOException {
        try (Response response = resource.getToolGroups("en");
                InputStream entity = (InputStream) response.getEntity()) {
            Map<String, JsonObject> groups = new HashMap<>();
            for (JsonElement group : JsonParser.parseString(new String(entity.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonArray()) {
                groups.put(group.getAsJsonObject().get("uid").getAsString(), group.getAsJsonObject());
            }
            return groups;
        }
    }

    private static int status(Response response) {
        try (response) {
            return response.getStatus();
        }
    }

    private static class TestTool implements Tool {

        @Override
        public String getUID() {
            return "test-tool";
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return "Test";
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return "Test";
        }

        @Override
        public List<ToolInput> getInputs(@Nullable Locale locale) {
            return List.of();
        }

        @Override
        public String call(Map<String, Object> inputs, ToolContext context) {
            return "";
        }
    }
}
