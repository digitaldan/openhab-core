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
 * The {@link ToolPermissions} service checks whether a caller may call a {@link Tool}. It is used for all tool calls,
 * regardless of their {@link ToolSource}.
 * <p>
 * The following rules apply:
 * <ul>
 * <li>{@link Tool#isAdminOnly() Admin only} tools can only be called by administrators.</li>
 * <li>Calls to {@link ToolEffect#RISKY risky} tools from a model or a sentence must be confirmed by the user. Calls
 * from MCP clients and rules are allowed, as MCP clients ask their own users and rules have no user to ask.</li>
 * </ul>
 * Item access is not checked here. Tools that read or command Items check it with
 * {@code org.openhab.core.voice.security.ItemPermissionResolver}, as only the tool knows which Items a call uses.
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
}
