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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.auth.Role;
import org.openhab.core.io.rest.LocaleService;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolRegistry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.core.Response;

/**
 * Tests for {@link ToolResource}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolResourceTest {

    private static final ToolGroup RULE_TOOLS = new TestGroup("rule-tools", "Rules as tools", null, false, true);
    private static final ToolGroup GENERAL = new TestGroup("general", "Date and time", null, false, false);
    private static final ToolGroup LOGS = new TestGroup("mcp-logs", "Logs", "MCP Server", true, true);
    private static final ToolGroup PLAYLISTS = new TestGroup("sonos.playlists", "Playlists", "Sonos", false, false);
    private static final ToolGroup ZONES = new TestGroup("sonos.zones", "Zones", "Sonos", false, false);
    private static final ToolGroup BUNDLE = new TestGroup("bundle.org.example", "org.example", "org.example", false,
            false);

    private final LocaleService localeService = mock(LocaleService.class);
    private final ToolGroupRegistry toolGroupRegistry = mock(ToolGroupRegistry.class);
    private final ToolRegistry toolRegistry = mock(ToolRegistry.class);
    private final List<Tool> tools = new ArrayList<>();
    private final ToolResource resource = new ToolResource(localeService, toolGroupRegistry, toolRegistry);

    @BeforeEach
    public void setUp() {
        Map<String, ToolGroup> groups = Map.of("sonos.zones", ZONES, "mcp-logs", LOGS, "rule-tools", RULE_TOOLS,
                "sonos.playlists", PLAYLISTS, "general", GENERAL);
        when(localeService.getLocale(null)).thenReturn(Locale.ENGLISH);
        when(localeService.getLocale("de")).thenReturn(Locale.GERMAN);
        when(toolGroupRegistry.getAll()).thenReturn(groups.values());
        when(toolGroupRegistry.get(any())).thenAnswer(invocation -> groups.get(invocation.getArgument(0)));
        when(toolGroupRegistry.getGroup(any())).thenAnswer(invocation -> {
            String uid = invocation.<Tool> getArgument(0).getGroup();
            return uid == null ? BUNDLE : groups.get(uid);
        });
        when(toolGroupRegistry.getAccess(any())).thenReturn(ToolAccess.USERS);
        when(toolGroupRegistry.getToolAccess(any())).thenAnswer(invocation -> {
            Tool tool = invocation.getArgument(0);
            return "rule-tools".equals(tool.getGroup()) ? tool.getAccess() : null;
        });
        when(toolGroupRegistry.canSetToolAccess(any()))
                .thenAnswer(invocation -> invocation.<Tool> getArgument(0).getAccessName() != null);
        when(toolRegistry.get(any())).thenAnswer(invocation -> tools.stream()
                .filter(tool -> tool.getUID().equals(invocation.getArgument(0))).findFirst().orElse(null));
        when(toolRegistry.getAll()).thenAnswer(invocation -> List.copyOf(tools));
    }

    @Test
    public void onlyAdministratorsCanUseIt() {
        assertArrayEquals(new String[] { Role.ADMIN },
                Objects.requireNonNull(ToolResource.class.getAnnotation(RolesAllowed.class)).value());
        for (Method method : ToolResource.class.getDeclaredMethods()) {
            assertNull(method.getAnnotation(RolesAllowed.class), method.getName());
            assertNull(method.getAnnotation(PermitAll.class), method.getName());
        }
    }

    @Test
    public void coreGroupsComeFirstThenTheOnesOfAddons() throws IOException {
        assertEquals(List.of("general", "rule-tools", "mcp-logs", "sonos.playlists", "sonos.zones"), uids(getGroups()));
    }

    @Test
    public void groupHasItsToolsAndTheirAccess() throws IOException {
        tools.add(new TestTool("rule:movie", "Movie mode", "rule-tools", ToolAccess.USERS));
        tools.add(new TestTool("rule:alarm", "alarm", "rule-tools", null));

        assertEquals(JsonParser.parseString(
                """
                        { "uid": "rule-tools", "label": "Rules as tools", "description": "en", "access": "USERS",
                          "defaultAccess": "EVERYONE", "administratorsOnly": false, "toolAccess": true, "tools": [
                            { "uid": "rule:alarm", "label": "alarm", "effect": "CHANGE", "accessEditable": false },
                            { "uid": "rule:movie", "label": "Movie mode", "effect": "CHANGE", "access": "USERS", "accessEditable": false } ] }"""),
                getGroup("rule-tools"));
    }

    @Test
    public void accessOfAToolIsOnlyShownWhereItCounts() throws IOException {
        tools.add(new TestTool("time", "Time", "general", ToolAccess.EVERYONE));
        tools.add(new TestTool("logs", "Logs", "mcp-logs", ToolAccess.EVERYONE));

        for (String uid : List.of("general", "mcp-logs")) {
            JsonObject group = getGroup(uid);
            assertFalse(group.get("toolAccess").getAsBoolean());
            assertFalse(group.getAsJsonArray("tools").get(0).getAsJsonObject().has("access"));
        }
        assertEquals("MCP Server", getGroup("mcp-logs").get("section").getAsString());
        assertTrue(getGroup("mcp-logs").get("administratorsOnly").getAsBoolean());
    }

    @Test
    public void textsAreInTheLanguageOfTheRequest() throws IOException {
        JsonObject group = parse(resource.getToolGroups("de")).get(0).getAsJsonObject();

        assertEquals("de", group.get("description").getAsString());
    }

    @Test
    public void toolsWithoutAGroupAreInTheGroupOfTheirBundle() throws IOException {
        assertFalse(uids(getGroups()).contains("bundle.org.example"));
        assertEquals(404, status(resource.setToolGroupAccess("bundle.org.example", "USERS")));
        assertEquals(404, status(resource.resetToolGroupAccess("bundle.org.example")));

        tools.add(new TestTool("example", "Example", null, null));

        JsonObject group = getGroup("bundle.org.example");
        assertEquals("org.example", group.get("section").getAsString());
        assertEquals("example", uids(group.getAsJsonArray("tools")).getFirst());
        assertEquals(200, status(resource.setToolGroupAccess("bundle.org.example", "USERS")));
        verify(toolGroupRegistry).setAccess(BUNDLE, ToolAccess.USERS);
        assertEquals(200, status(resource.resetToolGroupAccess("bundle.org.example")));
        verify(toolGroupRegistry).setAccess(BUNDLE, null);
    }

    @Test
    public void toolsOfAnUnknownGroupAreLeftOut() throws IOException {
        tools.add(new TestTool("lost", "Lost", "missing", null));

        assertFalse(getGroups().toString().contains("lost"));
        assertEquals(404, status(resource.setToolGroupAccess("missing", "USERS")));
    }

    @Test
    public void failingToolsDoNotBreakTheList() throws IOException {
        Tool withoutGroup = mock(Tool.class);
        when(withoutGroup.getGroup()).thenThrow(new IllegalStateException("broken"));
        Tool withoutLabel = mock(Tool.class);
        when(withoutLabel.getGroup()).thenReturn("general");
        when(withoutLabel.getLabel(any())).thenThrow(new IllegalStateException("broken"));
        Tool withNullLabel = mock(Tool.class);
        when(withNullLabel.getGroup()).thenReturn("general");
        tools.addAll(List.of(withoutGroup, withoutLabel, withNullLabel, new TestTool("time", "Time", "general", null),
                new TestTool("example", "Example", null, null)));

        assertEquals(6, getGroups().size());
        assertEquals(List.of("time"), uids(getGroup("general").getAsJsonArray("tools")));
        assertEquals(200, status(resource.setToolGroupAccess("bundle.org.example", "USERS")));
    }

    @ParameterizedTest
    @EnumSource(ToolAccess.class)
    public void accessIsSet(ToolAccess access) {
        assertEquals(200, status(resource.setToolGroupAccess("general", access.name() + "\n")));

        verify(toolGroupRegistry).setAccess(GENERAL, access);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "everybody", "LIMITED", "\"USERS\"", "users" })
    public void unknownAccessIsRefused(String access) {
        assertEquals(400, status(resource.setToolGroupAccess("general", access)));
        assertEquals(400, status(resource.setToolGroupAccess("general", null)));

        verify(toolGroupRegistry, never()).setAccess(any(), any());
    }

    @Test
    public void impossibleAccessIsRefused() {
        doThrow(new IllegalArgumentException()).when(toolGroupRegistry).setAccess(LOGS, ToolAccess.EVERYONE);

        assertEquals(400, status(resource.setToolGroupAccess("mcp-logs", "EVERYONE")));
        assertEquals(200, status(resource.setToolGroupAccess("mcp-logs", "ADMINISTRATORS")));
    }

    @Test
    public void accessIsReset() {
        assertEquals(200, status(resource.resetToolGroupAccess("general")));

        verify(toolGroupRegistry).setAccess(GENERAL, null);
    }

    @Test
    public void accessOfAToolIsSetAndReset() throws IOException {
        Tool tool = new TestTool("thing-action:a", "Reboot", "rule-tools", null, "reboot");
        tools.add(tool);
        assertTrue(getGroup("rule-tools").getAsJsonArray("tools").get(0).getAsJsonObject().get("accessEditable")
                .getAsBoolean());

        assertEquals(200, status(resource.setToolAccess("thing-action:a", "USERS")));
        verify(toolGroupRegistry).setToolAccess(tool, ToolAccess.USERS);
        assertEquals(200, status(resource.resetToolAccess("thing-action:a")));
        verify(toolGroupRegistry).setToolAccess(tool, null);
        assertEquals(400, status(resource.setToolAccess("thing-action:a", "everybody")));
        assertEquals(404, status(resource.setToolAccess("missing", "USERS")));
        assertEquals(404, status(resource.resetToolAccess("missing")));
    }

    @Test
    public void accessOfAToolThatCannotBeSetIsRefused() {
        Tool tool = new TestTool("time", "Time", "general", null);
        tools.add(tool);
        doThrow(new IllegalArgumentException()).when(toolGroupRegistry).setToolAccess(eq(tool), any());

        assertEquals(400, status(resource.setToolAccess("time", "USERS")));
        assertEquals(400, status(resource.resetToolAccess("time")));
    }

    private static int status(Response response) {
        try (response) {
            return response.getStatus();
        }
    }

    private JsonArray getGroups() throws IOException {
        return parse(resource.getToolGroups(null));
    }

    private JsonObject getGroup(String uid) throws IOException {
        for (var group : getGroups()) {
            if (uid.equals(group.getAsJsonObject().get("uid").getAsString())) {
                return group.getAsJsonObject();
            }
        }
        throw new AssertionError("There is no group " + uid);
    }

    private static JsonArray parse(Response response) throws IOException {
        try (response; InputStream entity = (InputStream) response.getEntity()) {
            assertEquals(200, response.getStatus());
            return JsonParser.parseString(new String(entity.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray();
        }
    }

    private static List<String> uids(JsonArray elements) {
        return elements.asList().stream().map(element -> element.getAsJsonObject().get("uid").getAsString()).toList();
    }

    private record TestGroup(String uid, String label, @Nullable String section, boolean administratorsOnly,
            boolean toolAccess) implements ToolGroup {

        @Override
        public String getUID() {
            return uid;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return label;
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return String.valueOf(locale);
        }

        @Override
        public @Nullable String getSection(@Nullable Locale locale) {
            return section;
        }

        @Override
        public ToolAccess getDefaultAccess() {
            return ToolAccess.EVERYONE;
        }

        @Override
        public boolean isAdministratorsOnly() {
            return administratorsOnly;
        }

        @Override
        public boolean hasToolAccess() {
            return toolAccess;
        }
    }

    private record TestTool(String uid, String label, @Nullable String group, @Nullable ToolAccess access,
            @Nullable String accessName) implements Tool {

        TestTool(String uid, String label, @Nullable String group, @Nullable ToolAccess access) {
            this(uid, label, group, access, null);
        }

        @Override
        public @Nullable String getAccessName() {
            return accessName;
        }

        @Override
        public String getUID() {
            return uid;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return label;
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return "";
        }

        @Override
        public List<ToolInput> getInputs(@Nullable Locale locale) {
            return List.of();
        }

        @Override
        public ToolEffect getEffect() {
            return ToolEffect.CHANGE;
        }

        @Override
        public @Nullable String getGroup() {
            return group;
        }

        @Override
        public @Nullable ToolAccess getAccess() {
            return access;
        }

        @Override
        public String call(Map<String, Object> inputs, ToolContext context) {
            return "";
        }
    }
}
