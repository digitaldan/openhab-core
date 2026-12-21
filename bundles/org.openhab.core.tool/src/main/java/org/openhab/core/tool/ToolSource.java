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
 * The {@link ToolSource} enum defines the source of a {@link Tool} call.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public enum ToolSource {
    /** A model chose the tool during a voice or chat conversation. */
    MODEL,
    /** A spoken or typed request matched one of the tool's sentences. */
    SENTENCE,
    /** An MCP client called the tool. */
    MCP,
    /** A rule or script called the tool. */
    RULE
}
