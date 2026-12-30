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
package org.openhab.core.io.rest.voice.internal;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A DTO with the users assigned to audio sources and the users that can be assigned.
 *
 * @author Dan Cunningham - Initial contribution
 */
@Schema(name = "AudioSourceUsers")
public class AudioSourceUsersDTO {
    public List<SourceDTO> sources;
    public List<UserDTO> users;

    @Schema(name = "AudioSourceUser")
    public static class SourceDTO {
        public String id;
        public String label;
        @Schema(description = "the assigned user, missing if there is none")
        public String user;
        @Schema(description = "whether the source is currently available")
        public boolean available;
    }

    @Schema(name = "AssignableUser")
    public static class UserDTO {
        public String name;
        public boolean admin;
    }
}
