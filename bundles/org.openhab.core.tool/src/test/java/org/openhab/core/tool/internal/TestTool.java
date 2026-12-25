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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolInput;

/**
 * A {@link Tool} for tests.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
record TestTool(String uid, ToolEffect effect, ToolAccess access, Set<String> tags) implements Tool {

    TestTool(String uid) {
        this(uid, ToolEffect.CHANGE, ToolAccess.LIMITED, Set.of());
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
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of();
    }

    @Override
    public ToolEffect getEffect() {
        return effect;
    }

    @Override
    public Set<String> getTags() {
        return tags;
    }

    @Override
    public ToolAccess getAccess() {
        return access;
    }

    @Override
    public String call(Map<String, Object> inputs, ToolContext context) {
        return uid;
    }
}
