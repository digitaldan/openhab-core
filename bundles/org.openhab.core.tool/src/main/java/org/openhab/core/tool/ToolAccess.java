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
 * The access a caller needs to use a {@link Tool}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public enum ToolAccess {
    /**
     * Every user may use the tool. It can only use what was shared: Items according to their permission, or a rule or
     * MCP server that was shared as a tool. A tool that can reach anything else needs {@link #FULL}.
     */
    LIMITED,
    /** Only administrators may use the tool, and only if full access is turned on in the settings. */
    FULL
}
