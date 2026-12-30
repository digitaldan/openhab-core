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

import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.registry.Identifiable;

/**
 * A group of tools that share one {@link ToolAccess} setting. Administrators choose for each group who may use it.
 * <p>
 * An add-on that offers tools provides its groups through a {@link ToolGroupProvider}, and each {@link Tool} names its
 * group in {@link Tool#getGroup()}. A group can also stand for something that is not a tool, such as access to Items
 * that are not shared.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public interface ToolGroup extends Identifiable<String> {

    /**
     * Returns the unique identifier of the group. It may contain letters, digits, dots, dashes and underscores. An
     * add-on starts it with its own name, e.g. {@code sonos.playlists}.
     *
     * @return the group UID
     */
    @Override
    String getUID();

    /**
     * Returns a localized label that can be used within UIs.
     *
     * @param locale the locale to provide the label for, or {@code null} for the default locale
     * @return the label
     */
    String getLabel(@Nullable Locale locale);

    /**
     * Returns a localized description of what someone who may use the group can do.
     *
     * @param locale the locale to provide the description for, or {@code null} for the default locale
     * @return the description
     */
    String getDescription(@Nullable Locale locale);

    /**
     * Returns the localized title of the section in which UIs show the group. For the groups of an add-on, it is the
     * name of the add-on.
     *
     * @param locale the locale to provide the title for, or {@code null} for the default locale
     * @return the title, or {@code null} for the general groups of openHAB itself
     */
    default @Nullable String getSection(@Nullable Locale locale) {
        return null;
    }

    /**
     * Returns the access until an administrator chooses one. An add-on should only return anything else than
     * {@link ToolAccess#OFF} if an administrator already decided to use its tools in another way.
     *
     * @return the default access
     */
    default ToolAccess getDefaultAccess() {
        return ToolAccess.OFF;
    }

    /**
     * Returns whether only administrators can be allowed to use the group. This is needed for everything that openHAB
     * itself only lets administrators do, as other users could otherwise do it through an assistant.
     *
     * @return {@code true} if the access can only be {@link ToolAccess#OFF} or {@link ToolAccess#ADMINISTRATORS}
     */
    default boolean isAdministratorsOnly() {
        return false;
    }

    /**
     * Returns whether a tool of the group can have an access of its own, see {@link Tool#getAccess()} and
     * {@link Tool#getAccessName()}.
     *
     * @return {@code true} if the access of a tool replaces the one of the group
     */
    default boolean hasToolAccess() {
        return false;
    }
}
