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
package org.openhab.core.voice.security;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.items.Item;
import org.openhab.core.tool.ToolCaller;

/**
 * Defines a utility service to resolve the permission for an item for Human Language Interpreters.
 * <p>
 * The permission rules are as follows:
 * <ul>
 * <li>Explicit configuration: An Item can explicitly set the permission via the {@code permission} property in the
 * {@code voiceSystem} metadata namespace.</li>
 * <li>Inheritance: If no explicit configuration is found on the Item itself, it inherits permissions from its parent
 * groups.</li>
 * <li>Merging and Priority: Parent permissions are merged. Within the same layer, the following prioritization applies:
 * {@link ItemPermission#NO_ACCESS} > {@link ItemPermission#READ_ONLY} > {@link ItemPermission#READ_WRITE}.
 * The closest parent layer has priority over further away layers.</li>
 * <li>System Default: If no explicit configuration is found on the Item or any of its ancestors, the system-wide
 * default is used.</li>
 * <li>Group members: As a command sent to a group is forwarded to all of its members, a group that would be
 * {@link ItemPermission#READ_WRITE} according to the rules above is only {@link ItemPermission#READ_ONLY} if any of its
 * (nested) members is not {@link ItemPermission#READ_WRITE}.</li>
 * <li>Groups with a function: As the state of such a group is calculated from the states of its members, the group is
 * {@link ItemPermission#NO_ACCESS} if any of its (nested) members is. This does not change what its members
 * inherit.</li>
 * </ul>
 * An administrator also chooses who may use Items at all, and who may use all of them whatever these rules say, see
 * {@link #getPermission(Item, ToolCaller)}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public interface ItemPermissionResolver {
    String VOICE_SYSTEM_NAMESPACE = "voiceSystem";
    String PERMISSION_PROPERTY = "permission";
    String SYSTEM_DEFAULT_SOURCE = "system:default";

    /**
     * Adds a listener that is notified whenever item access may have changed.
     * <p>
     * Listeners are notified on item registry, {@code voiceSystem} metadata and configuration changes, but not on group
     * membership changes made through {@link org.openhab.core.items.GroupItem#addMember(Item)}, which raise no event.
     * Callers that keep results must therefore check the permission again before using an item.
     * 
     * @param listener the listener to add
     */
    void addItemAccessChangeListener(Runnable listener);

    /**
     * Removes a previously registered item access change listener.
     * 
     * @param listener the listener to remove
     */
    void removeItemAccessChangeListener(Runnable listener);

    /**
     * Returns the {@link ItemPermission} for an item, resolved from the current item and metadata state.
     *
     * @param item the item to check
     * @return the item permission
     */
    ItemPermission getPermission(Item item);

    /**
     * Returns the {@link ItemPermission} for an item and a caller. A caller who may not use the group
     * {@link org.openhab.core.tool.ToolGroupRegistry#ITEMS} has no access to any item. A caller who may also use the
     * group {@link org.openhab.core.tool.ToolGroupRegistry#UNSHARED_ITEMS} can read and command all items. For everyone
     * else, it is the permission of the item.
     *
     * @param item the item to check
     * @param caller the caller
     * @return the item permission
     * @since 5.4.0
     */
    default ItemPermission getPermission(Item item, ToolCaller caller) {
        return getPermission(item);
    }

    /**
     * Returns whether an item is accessible for a caller, see {@link #getPermission(Item, ToolCaller)}.
     *
     * @param item the item to check
     * @param caller the caller
     * @return true if the item is accessible, false otherwise
     * @since 5.4.0
     */
    default boolean isAccessible(Item item, ToolCaller caller) {
        return getPermission(item, caller) != ItemPermission.NO_ACCESS;
    }

    /**
     * Returns whether a caller may use items at all, i.e. the group
     * {@link org.openhab.core.tool.ToolGroupRegistry#ITEMS}.
     *
     * @param caller the caller
     * @return true if the caller may use items, false if no item is accessible for the caller
     * @since 5.4.0
     */
    default boolean canUseItems(ToolCaller caller) {
        return true;
    }

    /**
     * Returns whether an item is accessible for {@link org.openhab.core.voice.text.HumanLanguageInterpreter}s.
     *
     * @param item the item to check
     * @return true if the item is accessible, false otherwise
     */
    default boolean isAccessible(Item item) {
        return getPermission(item) != ItemPermission.NO_ACCESS;
    }

    /**
     * Gets the {@link ItemPermissionDetails} for an item.
     *
     * @param item the item to check
     * @return the item permission details (the item permission and its source)
     */
    ItemPermissionDetails getItemPermissionDetails(Item item);

    record ItemPermissionDetails(ItemPermission permission, @Nullable String source) {
    }
}
