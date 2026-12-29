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
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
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

    @Test
    public void usesTheDefaultAccessUntilOneIsChosen() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), LIGHTS, SCRIPTS);

        assertEquals(ToolAccess.EVERYONE, registry.getAccess(LIGHTS));
        assertEquals(ToolAccess.OFF, registry.getAccess(SCRIPTS));

        registry.modified(Map.of("lights", " users ", "scripts", "ADMINISTRATORS", "component.id", 5L));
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
    public void groupsWithAnInvalidUidAreLeftOut() {
        TestGroupRegistry registry = new TestGroupRegistry(Map.of(), new TestGroup("a:b", ToolAccess.EVERYONE), LIGHTS);

        assertNull(registry.get("a:b"));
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
