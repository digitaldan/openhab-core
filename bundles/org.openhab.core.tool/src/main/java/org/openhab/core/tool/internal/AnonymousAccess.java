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
import org.openhab.core.config.core.ConfigParser;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;

/**
 * Reads from the settings of the REST API whether callers without a user have the user role, so that they have the same
 * access here as there.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = AnonymousAccess.class, configurationPid = AnonymousAccess.API_SECURITY_PID)
public class AnonymousAccess {

    static final String API_SECURITY_PID = "org.openhab.restauth";
    static final String CONFIG_IMPLICIT_USER_ROLE = "implicitUserRole";

    private volatile boolean allowed;

    @Activate
    public AnonymousAccess(Map<String, Object> config) {
        modified(config);
    }

    @Modified
    protected final void modified(Map<String, Object> config) {
        allowed = ConfigParser.valueAsOrElse(config.get(CONFIG_IMPLICIT_USER_ROLE), Boolean.class, true);
    }

    boolean isAllowed() {
        return allowed;
    }
}
