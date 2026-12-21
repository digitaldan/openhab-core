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

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Selects the {@link Tool}s offered for a request from the {@link ToolRegistry}.
 * <p>
 * A selection is a list of tool UIDs. A selection that contains {@code *} selects all tools the caller may use, and an
 * empty selection selects none. Tools come and go at runtime, e.g. when a rule is edited, so a selection is resolved
 * for each request.
 *
 * @author Florian Hotze - Initial contribution
 * @author Dan Cunningham - Move out of LLMToolRegistry
 */
@NonNullByDefault
public class ToolSelection {

    /** Selects all tools the caller may use. */
    public static final String ALL = "*";

    private final Logger logger = LoggerFactory.getLogger(ToolSelection.class);
    private final ToolRegistry registry;

    public ToolSelection(ToolRegistry registry) {
        this.registry = registry;
    }

    /**
     * Returns the selected tools that the caller may use.
     *
     * @param uids the tool UIDs, containing {@code *} for all tools the caller may use, or empty for none
     * @param caller the caller
     * @return the available tools, sorted by UID
     */
    public List<Tool> select(List<String> uids, ToolCaller caller) {
        Set<String> selected = uids.stream().map(String::trim).filter(uid -> !uid.isEmpty())
                .collect(Collectors.toSet());
        if (selected.isEmpty()) {
            return List.of();
        }
        List<Tool> tools = registry.getTools(caller, Set.of());
        if (selected.contains(ALL)) {
            return tools;
        }
        List<Tool> selectedTools = tools.stream().filter(tool -> selected.contains(tool.getUID())).toList();
        if (logger.isDebugEnabled() && selectedTools.size() < selected.size()) {
            Set<String> found = selectedTools.stream().map(Tool::getUID).collect(Collectors.toSet());
            logger.debug("Tools {} are not available", selected.stream().filter(uid -> !found.contains(uid)).toList());
        }
        return selectedTools;
    }

    /**
     * Splits a comma separated list of tool UIDs.
     *
     * @param uids comma separated tool UIDs, {@code *} or {@code null} for all tools, or blank for none
     * @return the tool UIDs, empty if {@code uids} is blank
     */
    public static List<String> parse(@Nullable String uids) {
        if (uids == null) {
            return List.of(ALL);
        }
        if (uids.isBlank()) {
            return List.of();
        }
        return Arrays.stream(uids.split(",")).map(String::trim).filter(uid -> !uid.isEmpty()).toList();
    }
}
