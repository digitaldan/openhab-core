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
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.registry.Registry;

/**
 * The {@link ToolGroupRegistry} holds the {@link ToolGroup}s and the access an administrator chose for each of them.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public interface ToolGroupRegistry extends Registry<ToolGroup, String> {

    /** Items that are shared with assistants, see the Item permissions. */
    String ITEMS = "items";
    /** All other Items. */
    String UNSHARED_ITEMS = "unshared-items";
    /** The date, the time and other information that does not say anything about the home. */
    String GENERAL = "general";
    /** Commands that are sent later. */
    String SCHEDULES = "schedules";
    /** Rules that can be called as a tool. */
    String RULE_TOOLS = "rule-tools";
    /** Reading and changing the configuration of Items, Things and links. */
    String MODEL = "model";
    /** Reading and changing rules. */
    String RULES = "rules";
    /**
     * The REST API, with the rights of the user. The MCP server add-on provides this group. It also decides whether the
     * REST API accepts the token of an MCP client.
     */
    String REST_API = "rest-api";

    /**
     * Returns the group of a tool. A tool that does not name a group belongs to a group for all such tools of its
     * bundle, which is not part of the registry.
     *
     * @param tool the tool
     * @return the group, or {@code null} if the tool names a group that does not exist
     */
    @Nullable
    ToolGroup getGroup(Tool tool);

    /**
     * Returns who may use a group.
     *
     * @param group the group
     * @return the access an administrator chose, or the default access of the group
     */
    ToolAccess getAccess(ToolGroup group);

    /**
     * Sets who may use a group.
     *
     * @param group the group
     * @param access the access, or {@code null} for the default access of the group
     * @throws IllegalArgumentException if the group is only for administrators and the access would let others use it
     * @throws IllegalStateException if the access could not be stored
     */
    void setAccess(ToolGroup group, @Nullable ToolAccess access);

    /**
     * Returns who may use a tool, if an administrator chose that for the tool itself. Nobody can use the tool while its
     * group is {@link ToolAccess#OFF}.
     *
     * @param tool the tool
     * @return the access, or {@code null} if the one of the group applies
     */
    @Nullable
    ToolAccess getToolAccess(Tool tool);

    /**
     * Returns whether {@link #setToolAccess(Tool, ToolAccess)} can be used for a tool.
     *
     * @param tool the tool
     * @return whether the access of the tool can be set
     */
    boolean canSetToolAccess(Tool tool);

    /**
     * Sets who may use a tool, see {@link Tool#getAccessName()}.
     *
     * @param tool the tool
     * @param access the access, or {@code null} to use the one of the group
     * @throws IllegalArgumentException if the access of the tool cannot be set
     * @throws IllegalStateException if the access could not be stored
     */
    void setToolAccess(Tool tool, @Nullable ToolAccess access);

    /**
     * Removes the access of a group and of its tools. It is called after what the group stands for was deleted, so that
     * something else with the same name does not get the access.
     *
     * @param groupUID the UID of the group, which does not have to exist any more
     * @throws IllegalStateException if the change could not be stored
     */
    void removeAccess(String groupUID);
}
