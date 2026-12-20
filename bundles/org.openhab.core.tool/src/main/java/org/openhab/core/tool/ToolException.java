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
 * An exception thrown when a {@link Tool} call fails. The message is returned to the caller, which may retry.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public class ToolException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    public ToolException() {
        super();
    }

    public ToolException(String message) {
        super(message);
    }

    public ToolException(String message, Throwable cause) {
        super(message, cause);
    }

    public ToolException(Throwable cause) {
        super(cause);
    }

    /**
     * Returns whether the conversation should end instead of letting the caller retry.
     *
     * @return {@code true} if the error is unrecoverable
     */
    public boolean isUnrecoverable() {
        return false;
    }
}
