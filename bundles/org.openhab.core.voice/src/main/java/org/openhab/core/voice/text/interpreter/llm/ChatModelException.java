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
package org.openhab.core.voice.text.interpreter.llm;

import java.io.Serial;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * An exception thrown when a {@link ChatModel} cannot be reached or returns an error. The request is then passed on to
 * the next interpreter.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public class ChatModelException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    public ChatModelException(String message) {
        super(message);
    }

    public ChatModelException(String message, Throwable cause) {
        super(message, cause);
    }
}
