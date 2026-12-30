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
package org.openhab.core.voice.text;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * The reply of a {@link HumanLanguageInterpreter} to a request in a conversation.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 *
 * @param text the text to show or speak to the user
 * @param expectsAnswer whether the text is a question the user should answer, so a voice dialog listens again after
 *            speaking it
 */
@NonNullByDefault
public record InterpreterReply(String text, boolean expectsAnswer) {

    /**
     * Creates a reply that ends the request.
     */
    public static InterpreterReply answer(String text) {
        return new InterpreterReply(text, false);
    }

    /**
     * Creates a reply that asks the user something.
     */
    public static InterpreterReply question(String text) {
        return new InterpreterReply(text, true);
    }
}
