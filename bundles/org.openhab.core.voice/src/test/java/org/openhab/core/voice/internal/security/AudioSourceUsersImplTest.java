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
package org.openhab.core.voice.internal.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.audio.AudioManager;
import org.openhab.core.audio.AudioSource;
import org.openhab.core.auth.Authentication;
import org.openhab.core.auth.GenericUser;
import org.openhab.core.auth.Role;
import org.openhab.core.auth.User;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.test.storage.VolatileStorageService;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolSource;

/**
 * Tests for {@link AudioSourceUsersImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class AudioSourceUsersImplTest {

    private static final String MIC = "kitchen-mic";

    private final AudioManager audioManager = mock(AudioManager.class);
    private final UserRegistry userRegistry = mock(UserRegistry.class);
    private final AudioSource source = mock(AudioSource.class);
    private final AudioSourceUsersImpl users = new AudioSourceUsersImpl(audioManager, userRegistry,
            new VolatileStorageService());

    @BeforeEach
    public void setUp() {
        when(source.getId()).thenReturn(MIC);
        when(audioManager.getSource(MIC)).thenReturn(source);
        user("kitchen", Role.USER);
    }

    @Test
    public void aSourceWithoutUserIsAnonymous() {
        assertEquals(ToolCaller.anonymous(ToolSource.MODEL, MIC), users.getCaller(source));
    }

    @Test
    public void usesTheAssignedUserWithItsCurrentRoles() {
        users.assignUser(MIC, "kitchen");
        assertEquals(caller("kitchen", Role.USER), users.getCaller(source));
        assertEquals(Map.of(MIC, "kitchen"), users.getAssignedUsers());

        user("kitchen", Role.ADMIN);
        assertEquals(caller("kitchen", Role.ADMIN), users.getCaller(source));

        users.removeUser(MIC);
        assertEquals(ToolCaller.anonymous(ToolSource.MODEL, MIC), users.getCaller(source));
    }

    @Test
    public void aDeletedUserHasNoRolesAndIsNotAnonymous() {
        users.assignUser(MIC, "kitchen");
        when(userRegistry.get("kitchen")).thenReturn(null);

        assertEquals(caller("kitchen"), users.getCaller(source));
    }

    @Test
    public void theLoginOfTheDeviceIsUsedInsteadOfAnAssignedUser() {
        user("admin", Role.ADMIN);
        users.assignUser(MIC, "admin");

        when(source.getAuthentication()).thenReturn(new Authentication("kitchen", Role.USER));
        assertEquals(caller("kitchen", Role.USER), users.getCaller(source));

        when(source.getAuthentication()).thenReturn(new Authentication("", Role.USER));
        assertEquals(ToolCaller.anonymous(ToolSource.MODEL, MIC), users.getCaller(source));
    }

    @Test
    public void aUserWithoutStoredRolesHasNone() {
        users.assignUser(MIC, "kitchen");
        User user = mock(User.class);
        doReturn(null).when(user).getRoles();
        when(userRegistry.get("kitchen")).thenReturn(user);

        assertEquals(caller("kitchen"), users.getCaller(source));
    }

    @Test
    public void aLoginOnlyHasRolesTheUserStillHas() {
        when(source.getAuthentication()).thenReturn(new Authentication("kitchen", Role.USER, Role.ADMIN));
        assertEquals(caller("kitchen", Role.USER), users.getCaller(source));
    }

    @Test
    public void refusesUnknownUsersAndSourcesWithALogin() {
        assertThrows(IllegalArgumentException.class, () -> users.assignUser(MIC, "nobody"));

        when(source.getAuthentication()).thenReturn(new Authentication("", Role.USER));
        assertThrows(IllegalArgumentException.class, () -> users.assignUser(MIC, "kitchen"));
        assertEquals(Map.of(), users.getAssignedUsers());
    }

    private void user(String name, String role) {
        GenericUser user = new GenericUser(name, Set.of(role));
        when(userRegistry.get(name)).thenReturn(user);
    }

    private static ToolCaller caller(String name, String... roles) {
        return new ToolCaller(ToolSource.MODEL, name, Set.of(roles), MIC);
    }
}
