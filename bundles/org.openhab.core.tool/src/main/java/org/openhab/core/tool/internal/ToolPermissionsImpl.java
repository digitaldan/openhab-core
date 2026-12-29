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
package org.openhab.core.tool.internal;

import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.auth.Role;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolPermissions;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ToolPermissionsImpl} decides with the access of a {@link ToolGroup} who may use its tools.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolPermissions.class, immediate = true)
public class ToolPermissionsImpl implements ToolPermissions {

    private final AnonymousAccess anonymousAccess;
    private final ToolGroupRegistry groups;

    @Activate
    public ToolPermissionsImpl(final @Reference AnonymousAccess anonymousAccess,
            final @Reference ToolGroupRegistry groups) {
        this.anonymousAccess = anonymousAccess;
        this.groups = groups;
    }

    @Override
    public Decision check(Tool tool, ToolCaller caller) {
        ToolGroup group = groups.getGroup(tool);
        if (group == null) {
            return Decision.DENY;
        }
        ToolAccess access = groups.getAccess(group);
        if (access != ToolAccess.OFF && group.hasToolAccess() && !group.isAdministratorsOnly()) {
            access = Objects.requireNonNullElse(tool.getAccess(), access);
        }
        if (!isAllowed(access, caller)) {
            return Decision.DENY;
        }
        if (tool.getEffect() == ToolEffect.RISKY) {
            return switch (caller.source()) {
                case MODEL, SENTENCE -> Decision.CONFIRM;
                case MCP, RULE -> Decision.ALLOW;
            };
        }
        return Decision.ALLOW;
    }

    @Override
    public boolean isAllowed(String group, ToolCaller caller) {
        ToolGroup toolGroup = groups.get(group);
        return toolGroup != null && isAllowed(groups.getAccess(toolGroup), caller);
    }

    private boolean isAllowed(ToolAccess access, ToolCaller caller) {
        return switch (access) {
            case OFF -> false;
            case EVERYONE -> hasAccess(caller);
            // A request without a login can have the user role too, e.g. from a trusted network.
            case USERS -> caller.isAdmin() || (caller.user() != null && hasAccess(caller));
            case ADMINISTRATORS -> caller.isAdmin();
        };
    }

    @Override
    public boolean hasAccess(ToolCaller caller) {
        return caller.isAdmin() || caller.roles().contains(Role.USER)
                || (caller.user() == null && anonymousAccess.isAllowed());
    }
}
