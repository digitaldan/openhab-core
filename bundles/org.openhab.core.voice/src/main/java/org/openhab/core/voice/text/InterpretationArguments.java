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

import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolSource;

/**
 * Arguments for {@link org.openhab.core.voice.VoiceManager} interpretation.
 *
 * @author Miguel Álvarez Díez - Initial contribution
 * @author Dan Cunningham - Add caller
 *
 * @param toolIdList comma separated UIDs of the tools to offer, {@code *} for all tools the caller may use, or empty
 *            for none
 * @param caller the caller of the request, used to check the permissions of tool calls
 */
@NonNullByDefault
public record InterpretationArguments(String hliIdList, String conversationId, String toolIdList,
        @Nullable String locationItem, @Nullable Locale locale, ToolCaller caller) {

    /**
     * Creates arguments for a caller without an authenticated user.
     */
    public InterpretationArguments(String hliIdList, String conversationId, String toolIdList,
            @Nullable String locationItem, @Nullable Locale locale) {
        this(hliIdList, conversationId, toolIdList, locationItem, locale, ToolCaller.anonymous(ToolSource.MODEL, null));
    }
}
