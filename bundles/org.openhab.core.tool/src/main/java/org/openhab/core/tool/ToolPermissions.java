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
 * The {@link ToolPermissions} decide which tools a caller may use. An administrator sets the {@link ToolAccess} of each
 * {@link ToolGroup}, and it applies to every caller in the same way, whether the request comes from chat, voice, an MCP
 * client or a rule.
 * <p>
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
     * Returns whether the caller may use a group of tools, or what the group stands for.
     *
     * @param group the UID of the {@link ToolGroup}
     * @param caller the caller
     * @return {@code true} if the caller may use the group, {@code false} if not or if there is no such group
     */
    boolean isAllowed(String group, ToolCaller caller);

    /**
     * Returns whether the caller has any access at all: users and administrators do, and requests without a login while
     * the implicit user role is on.
     *
     * @param caller the caller
     * @return {@code true} if the caller has access
     */
    boolean hasAccess(ToolCaller caller);
}
