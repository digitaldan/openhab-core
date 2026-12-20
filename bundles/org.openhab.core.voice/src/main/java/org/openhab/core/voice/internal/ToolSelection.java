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
package org.openhab.core.voice.internal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Selects {@link Tool}s from the {@link ToolRegistry} by UID.
 *
 * @author Florian Hotze - Initial contribution
 * @author Dan Cunningham - Move out of LLMToolRegistry
 */
@NonNullByDefault
public class ToolSelection {

    private final Logger logger = LoggerFactory.getLogger(ToolSelection.class);
    private final ToolRegistry registry;

    public ToolSelection(ToolRegistry registry) {
        this.registry = registry;
    }

    /**
     * Returns the tools with the given UIDs.
     *
     * @param uids comma separated tool UIDs, or {@code *} for all tools
     * @return the available tools, empty if {@code uids} is {@code null} or blank
     */
    public List<Tool> select(@Nullable String uids) {
        if (uids == null || uids.isBlank()) {
            return List.of();
        }
        return select(Arrays.stream(uids.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
    }

    /**
     * Returns the tools with the given UIDs.
     *
     * @param uids the tool UIDs, or a list containing {@code *} for all tools
     * @return the available tools
     */
    public List<Tool> select(List<String> uids) {
        if (uids.contains("*")) {
            return List.copyOf(registry.getAll());
        }
        List<Tool> tools = new ArrayList<>();
        for (String uid : uids) {
            Tool tool = registry.get(uid);
            if (tool == null) {
                logger.warn("Tool '{}' not available!", uid);
            } else {
                tools.add(tool);
            }
        }
        return tools;
    }
}
