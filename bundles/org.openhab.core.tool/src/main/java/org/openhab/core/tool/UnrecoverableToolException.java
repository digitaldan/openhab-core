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
 * An exception thrown when a {@link Tool} call fails and the conversation should end, e.g. because access was denied
 * or an Item is read-only.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public class UnrecoverableToolException extends ToolException {

    @Serial
    private static final long serialVersionUID = 1L;

    public UnrecoverableToolException(String message) {
        super(message);
    }

    public UnrecoverableToolException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public boolean isUnrecoverable() {
        return true;
    }
}
