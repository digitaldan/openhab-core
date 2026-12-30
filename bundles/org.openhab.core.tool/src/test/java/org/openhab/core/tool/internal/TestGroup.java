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

import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolGroup;

/**
 * A {@link ToolGroup} for tests.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
record TestGroup(String uid, ToolAccess defaultAccess, boolean administratorsOnly,
        boolean toolAccess) implements ToolGroup {

    TestGroup(String uid, ToolAccess defaultAccess) {
        this(uid, defaultAccess, false, false);
    }

    @Override
    public String getUID() {
        return uid;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return uid;
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return uid;
    }

    @Override
    public ToolAccess getDefaultAccess() {
        return defaultAccess;
    }

    @Override
    public boolean isAdministratorsOnly() {
        return administratorsOnly;
    }

    @Override
    public boolean hasToolAccess() {
        return toolAccess;
    }
}
