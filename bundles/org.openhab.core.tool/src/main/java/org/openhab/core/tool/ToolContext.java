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

import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The {@link ToolContext} record holds the details of a {@link Tool} call other than its inputs.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 *
 * @param caller the caller
 * @param locale the locale of the request, or {@code null} for the default locale
 * @param locationItem the name of the location Item the request refers to, or {@code null} if unknown
 * @param conversationId the id of the conversation the call belongs to, or {@code null} if there is none
 * @param text the text the user spoke or typed when a sentence matched, or {@code null} for other calls
 */
@NonNullByDefault
public record ToolContext(ToolCaller caller, @Nullable Locale locale, @Nullable String locationItem,
        @Nullable String conversationId, @Nullable String text) {

    /**
     * Creates a context without location, conversation or text.
     */
    public static ToolContext of(ToolCaller caller, @Nullable Locale locale) {
        return new ToolContext(caller, locale, null, null, null);
    }
}
