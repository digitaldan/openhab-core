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
package org.openhab.core.io.rest.core.internal.tool;

import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolGroup;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A DTO representing a {@link ToolGroup} with its tools and who may use it.
 *
 * @author Dan Cunningham - Initial contribution
 *
 * @param section the title of the section to show the group in, or {@code null} for the general groups
 * @param toolAccess whether a tool of the group can have an access of its own
 */
@Schema(name = "ToolGroup")
@NonNullByDefault
public record ToolGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String uid,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String label,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String description, @Nullable String section,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ToolAccess access,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ToolAccess defaultAccess,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean administratorsOnly,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean toolAccess,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ToolDTO> tools) {

    /**
     * A DTO representing a tool of the group.
     *
     * @param access the access of the tool itself, or {@code null} if it has the one of the group
     * @param accessEditable whether the access of the tool itself can be set with the REST API of the tools
     */
    @Schema(name = "ToolGroupTool")
    public record ToolDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String uid,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ToolEffect effect, @Nullable ToolAccess access,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean accessEditable) {
    }
}
