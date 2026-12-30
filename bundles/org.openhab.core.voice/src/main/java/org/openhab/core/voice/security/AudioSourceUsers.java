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
package org.openhab.core.voice.security;

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.audio.AudioSource;
import org.openhab.core.tool.ToolCaller;

/**
 * The {@link AudioSourceUsers} decide as which user something said to an {@link AudioSource} is done:
 * <ol>
 * <li>If the device logged in to openHAB, as the user it logged in with, see {@link AudioSource#getAuthentication()}.
 * </li>
 * <li>Otherwise as the user assigned to the audio source.</li>
 * <li>If no user is assigned, without a user.</li>
 * </ol>
 * It does not matter who started the dialog.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public interface AudioSourceUsers {

    /**
     * Returns the caller for something said to an audio source, with the roles its user has now. If the user does not
     * exist any more, the caller has no roles and therefore no access.
     *
     * @param source the audio source
     * @return the caller
     */
    ToolCaller getCaller(AudioSource source);

    /**
     * Returns the assigned users.
     *
     * @return the usernames, keyed by the id of the audio source
     */
    Map<String, String> getAssignedUsers();

    /**
     * Assigns a user to an audio source.
     *
     * @param sourceId the id of the audio source
     * @param username the username
     * @throws IllegalArgumentException if the user does not exist, or the audio source uses the login of its device
     */
    void assignUser(String sourceId, String username);

    /**
     * Removes the user assigned to an audio source.
     *
     * @param sourceId the id of the audio source
     */
    void removeUser(String sourceId);
}
