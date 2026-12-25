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

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * The {@link ToolPermissions} decide what a caller may do. Chat, voice, MCP clients and rules all follow the same
 * rules:
 * <ul>
 * <li>Users and administrators have limited access: they can use {@link ToolAccess#LIMITED} tools, with the Items
 * allowed by {@code org.openhab.core.voice.security.ItemPermissionResolver}.</li>
 * <li>Administrators have full access if it is turned on in the settings: they can use all tools and all Items.</li>
 * <li>Callers without a user have the same access as a user if the "Implicit User Role" setting of the API security is
 * on, otherwise none. Requests that the REST API gives the user role because they come from a trusted network keep
 * it.</li>
 * </ul>
 * Calls to {@link ToolEffect#RISKY risky} tools from a model or a sentence must be confirmed by the user. Calls from
 * MCP clients and rules are allowed, as MCP clients ask their own users and rules have no user to ask. A confirmation
 * helps to avoid mistakes, it does not restrict access.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public interface ToolPermissions {

    /**
     * The result of a permission check.
     */
    enum Decision {
        /** The call is allowed. */
        ALLOW,
        /** The call is allowed after the user confirms it. */
        CONFIRM,
        /** The call is denied and the tool is hidden from the caller. */
        DENY
    }

    /**
     * Checks whether the caller may call the tool.
     *
     * @param tool the tool
     * @param caller the caller
     * @return the decision
     */
    Decision check(Tool tool, ToolCaller caller);

    /**
     * Returns whether the caller has any access, i.e. may use {@link ToolAccess#LIMITED} tools.
     *
     * @param caller the caller
     * @return {@code true} if the caller has access
     */
    boolean hasAccess(ToolCaller caller);

    /**
     * Returns whether the caller has full access, i.e. may use all tools and all Items.
     *
     * @param caller the caller
     * @return {@code true} if the caller has full access
     */
    boolean hasFullAccess(ToolCaller caller);
}
