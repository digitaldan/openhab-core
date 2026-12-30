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
package org.openhab.core.tool;

import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.auth.Role;

/**
 * The {@link ToolCaller} record identifies the caller of a {@link Tool}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 *
 * @param source the source of the call
 * @param user the name of the authenticated user, or {@code null} if there is none, e.g. in a voice dialog
 * @param roles the roles of the caller, see {@link Role}
 * @param client the dialog, MCP client or rule that made the call, or {@code null} if unknown
 */
@NonNullByDefault
public record ToolCaller(ToolSource source, @Nullable String user, Set<String> roles, @Nullable String client) {

    public ToolCaller {
        roles = Set.copyOf(roles);
    }

    /**
     * Creates a caller without an authenticated user and without roles, e.g. for a voice dialog. What it may do depends
     * on the "Implicit User Role" setting, see {@link ToolPermissions}.
     */
    public static ToolCaller anonymous(ToolSource source, @Nullable String client) {
        return new ToolCaller(source, null, Set.of(), client);
    }

    /**
     * Returns whether the caller has the {@link Role#ADMIN} role.
     *
     * @return {@code true} if the caller is an administrator
     */
    public boolean isAdmin() {
        return roles.contains(Role.ADMIN);
    }
}
