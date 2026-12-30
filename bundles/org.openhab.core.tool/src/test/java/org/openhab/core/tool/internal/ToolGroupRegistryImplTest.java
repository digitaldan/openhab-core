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
package org.openhab.core.tool.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.util.Dictionary;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolGroup;

/**
 * Tests for {@link ToolGroupRegistryImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolGroupRegistryImplTest {

    private static final ToolGroup LIGHTS = new TestGroup("lights", ToolAccess.EVERYONE);
    private static final ToolGroup SCRIPTS = new TestGroup("scripts", ToolAccess.OFF, true, false);
    private static final ToolGroup THINGS = new TestGroup("things", ToolAccess.OFF, false, true);

    @Test
    public void usesTheDefaultAccessUntilOneIsChosen() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), LIGHTS, SCRIPTS);

        assertEquals(ToolAccess.EVERYONE, registry.getAccess(LIGHTS));
        assertEquals(ToolAccess.OFF, registry.getAccess(SCRIPTS));

        when(registry.configuration.getProperties()).thenReturn(
                new Hashtable<>(Map.of("lights", " users ", "scripts", "ADMINISTRATORS", "component.id", 5L)));
        registry.modified();
        assertEquals(ToolAccess.USERS, registry.getAccess(LIGHTS));
        assertEquals(ToolAccess.ADMINISTRATORS, registry.getAccess(SCRIPTS));
    }

    @Test
    public void findsTheAccessWhateverTheCaseOfItsKey() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("Lights", "OFF"), LIGHTS, SCRIPTS);
        assertEquals(ToolAccess.OFF, registry.getAccess(LIGHTS));

        registry.setAccess(SCRIPTS, ToolAccess.ADMINISTRATORS);
        assertEquals(ToolAccess.OFF, registry.getAccess(LIGHTS));

        registry.setAccess(LIGHTS, ToolAccess.USERS);
        assertEquals(ToolAccess.USERS, registry.getAccess(LIGHTS));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "all", "true", "EVERYONE,USERS" })
    public void nobodyCanUseAGroupWithAnInvalidAccess(String access) {
        assertEquals(ToolAccess.OFF, new TestGroupRegistry(Map.of("lights", access), LIGHTS).getAccess(LIGHTS));
    }

    @ParameterizedTest
    @EnumSource(names = { "EVERYONE", "USERS" })
    public void aGroupForAdministratorsCannotBeOpenedToOthers(ToolAccess access) throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("scripts", access.name()), SCRIPTS);

        assertEquals(ToolAccess.OFF, registry.getAccess(SCRIPTS));
        assertThrows(IllegalArgumentException.class, () -> registry.setAccess(SCRIPTS, access));
        verify(registry.configuration, never()).update(any());
        assertEquals(ToolAccess.OFF, registry.getAccess(new TestGroup("misconfigured", access, true, false)));
    }

    @Test
    public void setAccessIsInEffectAtOnceAndKeepsTheOtherGroups() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("scripts", "ADMINISTRATORS"), LIGHTS, SCRIPTS);
        when(registry.configuration.getProperties()).thenReturn(new Hashtable<>(Map.of("scripts", "ADMINISTRATORS")));

        registry.setAccess(LIGHTS, ToolAccess.USERS);

        assertEquals(ToolAccess.USERS, registry.getAccess(LIGHTS));
        assertEquals(ToolAccess.ADMINISTRATORS, registry.getAccess(SCRIPTS));
        assertEquals(Map.of("scripts", "ADMINISTRATORS", "lights", "USERS"), stored(registry));
    }

    @Test
    public void aLateNotificationDoesNotUndoANewerChange() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), LIGHTS, THINGS);
        registry.setAccess(THINGS, ToolAccess.USERS);
        registry.setAccess(LIGHTS, ToolAccess.OFF);
        when(registry.configuration.getProperties())
                .thenReturn(new Hashtable<>(Map.of("things", "USERS", "lights", "OFF")));

        // the one for the first change arrives after the second change
        registry.modified();

        assertEquals(ToolAccess.USERS, registry.getAccess(THINGS));
        assertEquals(ToolAccess.OFF, registry.getAccess(LIGHTS));
    }

    @Test
    public void setAccessWithoutAValueGoesBackToTheDefault() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("lights", "OFF"), LIGHTS);
        when(registry.configuration.getProperties()).thenReturn(new Hashtable<>(Map.of("lights", "OFF")));

        registry.setAccess(LIGHTS, null);

        assertEquals(ToolAccess.EVERYONE, registry.getAccess(LIGHTS));
        assertEquals(Map.of(), stored(registry));
    }

    @Test
    public void keepsTheAccessWhenItCannotBeStored() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), LIGHTS);
        doThrow(new IOException()).when(registry.configuration).update(any());

        assertThrows(IllegalStateException.class, () -> registry.setAccess(LIGHTS, ToolAccess.OFF));
        assertEquals(ToolAccess.EVERYONE, registry.getAccess(LIGHTS));
    }

    @Test
    public void accessOfAToolIsStoredNextToTheOneOfItsGroup() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("things", "USERS"), THINGS);
        when(registry.configuration.getProperties()).thenReturn(new Hashtable<>(Map.of("things", "USERS")));
        Tool reboot = tool("things", "test.reboot");
        assertNull(registry.getToolAccess(reboot));

        assertTrue(registry.canSetToolAccess(reboot));
        registry.setToolAccess(reboot, ToolAccess.ADMINISTRATORS);

        assertEquals(ToolAccess.ADMINISTRATORS, registry.getToolAccess(reboot));
        assertNull(registry.getToolAccess(tool("things", "test.send")));
        assertEquals(ToolAccess.USERS, registry.getAccess(THINGS));
        assertEquals(Map.of("things", "USERS", "things..test.reboot", "ADMINISTRATORS"), stored(registry));

        registry.setToolAccess(reboot, null);
        assertNull(registry.getToolAccess(reboot));
    }

    @Test
    public void nobodyCanUseAToolWithAnInvalidAccess() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("things..test.reboot", "all"), THINGS);

        assertEquals(ToolAccess.OFF, registry.getToolAccess(tool("things", "test.reboot")));
    }

    @Test
    public void accessOfAToolCannotBeSetWhereItDoesNotCount() throws IOException {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of("lights..on", "EVERYONE", "admin..on", "EVERYONE"),
                THINGS, LIGHTS, new TestGroup("admin", ToolAccess.OFF, true, true));

        for (Tool tool : List.of(tool("lights", "on"), tool("admin", "on"), tool("unknown", "on"),
                TestTool.inGroup("things"), tool("things", "a:b"))) {
            assertFalse(registry.canSetToolAccess(tool));
            assertThrows(IllegalArgumentException.class, () -> registry.setToolAccess(tool, ToolAccess.USERS));
            assertNull(registry.getToolAccess(tool));
        }
        verify(registry.configuration, never()).update(any());
    }

    @Test
    public void removeAccessAlsoRemovesTheOneOfTheTools() throws IOException {
        Map<String, Object> config = Map.of("things", "USERS", "Things..test.reboot", "OFF", "things.b", "USERS");
        TestGroupRegistry registry = new TestGroupRegistry(config, THINGS);
        when(registry.configuration.getProperties()).thenReturn(new Hashtable<>(config));

        registry.removeAccess("unknown");
        verify(registry.configuration, never()).update(any());

        registry.removeAccess("things");
        assertEquals(ToolAccess.OFF, registry.getAccess(THINGS));
        assertNull(registry.getToolAccess(tool("things", "test.reboot")));
        assertEquals(Map.of("things.b", "USERS"), stored(registry));
    }

    private static Tool tool(String group, String accessName) {
        Tool tool = mock(Tool.class);
        when(tool.getGroup()).thenReturn(group);
        when(tool.getAccessName()).thenReturn(accessName);
        when(tool.getUID()).thenReturn(accessName);
        return tool;
    }

    @Test
    public void groupsWithAnInvalidUidAreLeftOut() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), new TestGroup("a:b", ToolAccess.EVERYONE), LIGHTS,
                new TestGroup("a..b", ToolAccess.EVERYONE));

        assertNull(registry.get("a:b"));
        assertNull(registry.get("a..b"));
        assertEquals(LIGHTS, registry.get("lights"));
    }

    @Test
    public void groupsThatOnlyDifferInCaseAreLeftOut() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), LIGHTS, new TestGroup("Lights", ToolAccess.OFF));

        assertNull(registry.get("Lights"));
        assertEquals(LIGHTS, registry.get("lights"));
    }

    @Test
    public void findsTheGroupOfATool() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), LIGHTS);

        assertEquals(LIGHTS, registry.getGroup(TestTool.inGroup("lights")));
        assertNull(registry.getGroup(TestTool.inGroup("unknown")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> stored(TestGroupRegistry registry) throws IOException {
        ArgumentCaptor<Dictionary<String, Object>> properties = ArgumentCaptor.forClass(Dictionary.class);
        verify(registry.configuration).update(properties.capture());
        return Objects.requireNonNull((Hashtable<String, Object>) properties.getValue());
    }
}
