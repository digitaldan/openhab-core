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
package org.openhab.core.tool;

import java.util.List;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.common.registry.Registry;

/**
 * The {@link ToolRegistry} holds all {@link Tool}s, both those registered as OSGi services and those provided by
 * {@link ToolProvider}s.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public interface ToolRegistry extends Registry<Tool, String> {

    /**
     * Returns the tools the caller may use, i.e. those not denied by {@link ToolPermissions}.
     *
     * @param caller the caller
     * @param tags if not empty, only tools with at least one of these tags are returned
     * @return the tools, sorted by UID
     */
    List<Tool> getTools(ToolCaller caller, Set<String> tags);
}
