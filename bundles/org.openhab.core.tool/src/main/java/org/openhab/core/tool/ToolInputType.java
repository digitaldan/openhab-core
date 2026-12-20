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
 * The {@link ToolInputType} enum defines the types of a {@link ToolInput}. Each type maps to the Java type of the value
 * passed to {@link Tool#call}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public enum ToolInputType {
    /** A {@link Boolean}. */
    BOOLEAN,
    /** A {@link String}. */
    STRING,
    /** A {@link java.math.BigDecimal}. */
    NUMBER,
    /** A {@link Long}. */
    INTEGER,
    /** A {@link java.util.List} with elements of the type given by {@link ToolInput#items()}. */
    LIST,
    /** A {@link java.util.Map} of field names to values, with the fields given by {@link ToolInput#fields()}. */
    OBJECT
}
