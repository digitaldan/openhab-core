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
 * The {@link ToolEffect} enum describes the effect of calling a {@link Tool}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public enum ToolEffect {
    /** The tool only reads data, e.g. the state of an Item. */
    READ,
    /** The tool changes something, e.g. turns on a light. */
    CHANGE,
    /**
     * The tool makes a change that should not happen by mistake, e.g. unlocking a door. See {@link ToolPermissions}
     * for when the user must confirm the call.
     */
    RISKY
}
