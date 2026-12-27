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
package org.openhab.core.voice.internal.security;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.audio.AudioManager;
import org.openhab.core.audio.AudioSource;
import org.openhab.core.auth.Authentication;
import org.openhab.core.auth.User;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.storage.Storage;
import org.openhab.core.storage.StorageService;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.security.AudioSourceUsers;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * Implementation of {@link AudioSourceUsers}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = AudioSourceUsers.class)
public class AudioSourceUsersImpl implements AudioSourceUsers {

    private final AudioManager audioManager;
    private final UserRegistry userRegistry;
    private final Storage<String> storage;

    @Activate
    public AudioSourceUsersImpl(final @Reference AudioManager audioManager, final @Reference UserRegistry userRegistry,
            final @Reference StorageService storageService) {
        this.audioManager = audioManager;
        this.userRegistry = userRegistry;
        this.storage = storageService.getStorage(AudioSourceUsers.class.getName(), getClass().getClassLoader());
    }

    @Override
    public ToolCaller getCaller(AudioSource source) {
        String sourceId = source.getId();
        Authentication login = source.getAuthentication();
        if (login != null) {
            String username = login.getUsername();
            if (username.isEmpty()) {
                // not with the roles from when the device connected, as anonymous access may be off by now
                return ToolCaller.anonymous(ToolSource.MODEL, sourceId);
            }
            // The device may have logged in long ago, and roles may have been taken away since.
            Set<String> roles = getRoles(username).stream().filter(login.getRoles()::contains)
                    .collect(Collectors.toSet());
            return new ToolCaller(ToolSource.MODEL, username, roles, sourceId);
        }
        String username = storage.get(sourceId);
        return username == null ? ToolCaller.anonymous(ToolSource.MODEL, sourceId)
                : new ToolCaller(ToolSource.MODEL, username, getRoles(username), sourceId);
    }

    @SuppressWarnings("null") // the roles can be missing in a users file edited by hand
    private Set<String> getRoles(String username) {
        User user = userRegistry.get(username);
        return user != null && user.getRoles() != null ? user.getRoles() : Set.of();
    }

    @Override
    public Map<String, String> getAssignedUsers() {
        Map<String, String> users = new TreeMap<>();
        for (Map.Entry<String, @Nullable String> entry : storage.stream().toList()) {
            String username = entry.getValue();
            if (username != null) {
                users.put(entry.getKey(), username);
            }
        }
        return users;
    }

    @Override
    public void assignUser(String sourceId, String username) {
        if (userRegistry.get(username) == null) {
            throw new IllegalArgumentException("User '" + username + "' does not exist");
        }
        AudioSource source = audioManager.getSource(sourceId);
        if (source != null && source.getAuthentication() != null) {
            throw new IllegalArgumentException(
                    "Audio source '" + sourceId + "' uses the login of its device, so no user can be assigned");
        }
        storage.put(sourceId, username);
    }

    @Override
    public void removeUser(String sourceId) {
        storage.remove(sourceId);
    }
}
