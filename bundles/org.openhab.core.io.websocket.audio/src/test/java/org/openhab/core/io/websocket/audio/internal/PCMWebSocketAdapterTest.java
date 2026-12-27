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
package org.openhab.core.io.websocket.audio.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import java.security.Principal;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.core.auth.Authentication;
import org.openhab.core.auth.Role;

import jakarta.ws.rs.core.SecurityContext;

/**
 * Tests for {@link PCMWebSocketAdapter}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class PCMWebSocketAdapterTest {

    private final SecurityContext securityContext = mock(SecurityContext.class);

    @Test
    public void usesTheLoginOfTheDevice() {
        Principal principal = mock(Principal.class);
        when(principal.getName()).thenReturn("kitchen");
        when(securityContext.getUserPrincipal()).thenReturn(principal);
        when(securityContext.isUserInRole(Role.USER)).thenReturn(true);

        Authentication authentication = PCMWebSocketAdapter.authentication(securityContext);

        assertEquals("kitchen", authentication.getUsername());
        assertEquals(Set.of(Role.USER), authentication.getRoles());
    }

    @Test
    public void aDeviceWithoutLoginHasNoUsername() {
        when(securityContext.isUserInRole(Role.USER)).thenReturn(true);

        assertEquals("", PCMWebSocketAdapter.authentication(securityContext).getUsername());
    }
}
