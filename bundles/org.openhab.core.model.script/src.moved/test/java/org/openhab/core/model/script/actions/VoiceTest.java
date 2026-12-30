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
package org.openhab.core.model.script.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openhab.core.audio.AudioManager;
import org.openhab.core.auth.GenericUser;
import org.openhab.core.auth.Role;
import org.openhab.core.auth.User;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.model.script.internal.engine.action.VoiceActionService;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.VoiceManager;
import org.openhab.core.voice.text.InterpretationArguments;

/**
 * Tests for {@link Voice}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class VoiceTest {

    private final VoiceManager voiceManager = mock(VoiceManager.class);
    private final UserRegistry userRegistry = mock(UserRegistry.class);

    @BeforeEach
    public void setUp() {
        new VoiceActionService(voiceManager, mock(AudioManager.class), userRegistry);
    }

    @AfterEach
    public void tearDown() {
        VoiceActionService.voiceManager = null;
        VoiceActionService.audioManager = null;
        VoiceActionService.userRegistry = null;
    }

    @Test
    public void aRuleWithoutUserIsAnonymous() throws Exception {
        assertEquals(ToolCaller.anonymous(ToolSource.MODEL, null), callerFor(null));
    }

    @Test
    public void aRuleCanUseTheAccessOfAUser() throws Exception {
        when(userRegistry.get("alice")).thenReturn(new GenericUser("alice", Set.of(Role.ADMIN)));

        assertEquals(new ToolCaller(ToolSource.MODEL, "alice", Set.of(Role.ADMIN), null), callerFor("alice"));
    }

    @Test
    public void anUnknownUserHasNoRolesAndIsNotAnonymous() throws Exception {
        assertEquals(new ToolCaller(ToolSource.MODEL, "nobody", Set.of(), null), callerFor("nobody"));
        assertEquals(new ToolCaller(ToolSource.MODEL, "", Set.of(), null), callerFor(""));
    }

    @Test
    public void aUserWithoutStoredRolesHasNone() throws Exception {
        User user = mock(User.class);
        doReturn(null).when(user).getRoles();
        when(userRegistry.get("alice")).thenReturn(user);

        assertEquals(new ToolCaller(ToolSource.MODEL, "alice", Set.of(), null), callerFor("alice"));
    }

    private ToolCaller callerFor(@Nullable String user) throws Exception {
        clearInvocations(voiceManager);
        Voice.interpret("hello", null, null, null, user);
        ArgumentCaptor<InterpretationArguments> arguments = ArgumentCaptor.forClass(InterpretationArguments.class);
        verify(voiceManager).interpret(eq("hello"), arguments.capture());
        return arguments.getValue().caller();
    }
}
