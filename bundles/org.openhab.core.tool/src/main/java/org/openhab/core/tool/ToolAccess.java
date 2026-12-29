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
 * Who may use the tools of a {@link ToolGroup}. An administrator sets it for each group.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public enum ToolAccess {
    /** Nobody. */
    OFF,
    /**
     * Every user, and also requests without a login while the implicit user role is on.
     */
    EVERYONE,
    /** Users who are logged in. */
    USERS,
    /** Administrators only. */
    ADMINISTRATORS
}
