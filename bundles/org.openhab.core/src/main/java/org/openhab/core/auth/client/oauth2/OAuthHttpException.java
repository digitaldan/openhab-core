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
package org.openhab.core.auth.client.oauth2;

import java.io.Serial;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * This is thrown when the token endpoint answers with something other than tokens or an OAuth error response, e.g.
 * because it is overloaded. It carries the HTTP status of the answer.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public class OAuthHttpException extends OAuthException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int statusCode;

    public OAuthHttpException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public OAuthHttpException(String message, int statusCode, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
    }

    /**
     * Returns the HTTP status of the answer.
     *
     * @return the status code
     */
    public int getStatusCode() {
        return statusCode;
    }
}
