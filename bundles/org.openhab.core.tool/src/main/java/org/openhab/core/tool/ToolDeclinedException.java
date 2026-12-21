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

import java.io.Serial;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * An exception thrown by a {@link Tool} that does not handle a request. If the call came from a matched sentence, the
 * request is passed on to the next matching sentence or interpreter. Other callers treat it as a failed call.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public class ToolDeclinedException extends ToolException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ToolDeclinedException(String message) {
        super(message);
    }
}
