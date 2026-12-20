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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolPermissions;
import org.osgi.service.component.annotations.Component;

/**
 * The {@link ToolPermissionsImpl} is the implementation of the {@link ToolPermissions}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolPermissions.class)
public class ToolPermissionsImpl implements ToolPermissions {

    @Override
    public Decision check(Tool tool, ToolCaller caller) {
        if (tool.isAdminOnly() && !caller.isAdmin()) {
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
}
