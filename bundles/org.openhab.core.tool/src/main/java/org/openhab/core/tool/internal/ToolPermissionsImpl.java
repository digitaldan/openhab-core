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

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.auth.Role;
import org.openhab.core.config.core.ConfigParser;
import org.openhab.core.config.core.ConfigurableService;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolPermissions;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;

/**
 * Implementation of {@link ToolPermissions}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolPermissions.class, configurationPid = ToolPermissionsImpl.CONFIGURATION_PID, //
        property = Constants.SERVICE_PID + "=" + ToolPermissionsImpl.CONFIGURATION_PID)
@ConfigurableService(category = "system", label = "Assistant Access", description_uri = ToolPermissionsImpl.CONFIG_URI)
public class ToolPermissionsImpl implements ToolPermissions {

    static final String CONFIGURATION_PID = "org.openhab.assistantaccess";
    static final String CONFIG_URI = "system:assistantaccess";
    static final String CONFIG_FULL_ACCESS = "fullAccess";

    private final AnonymousAccess anonymousAccess;
    private volatile boolean fullAccess;

    @Activate
    public ToolPermissionsImpl(final @Reference AnonymousAccess anonymousAccess, Map<String, Object> config) {
        this.anonymousAccess = anonymousAccess;
        modified(config);
    }

    @Modified
    protected final void modified(Map<String, Object> config) {
        fullAccess = ConfigParser.valueAsOrElse(config.get(CONFIG_FULL_ACCESS), Boolean.class, false);
    }

    @Override
    public Decision check(Tool tool, ToolCaller caller) {
        boolean allowed = tool.getAccess() == ToolAccess.LIMITED ? hasAccess(caller) : hasFullAccess(caller);
        if (!allowed) {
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
    public boolean hasAccess(ToolCaller caller) {
        return caller.isAdmin() || caller.roles().contains(Role.USER)
                || (caller.user() == null && anonymousAccess.isAllowed());
    }

    @Override
    public boolean hasFullAccess(ToolCaller caller) {
        return fullAccess && caller.isAdmin();
    }
}
