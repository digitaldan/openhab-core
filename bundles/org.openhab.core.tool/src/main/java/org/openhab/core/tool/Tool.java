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

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.registry.Identifiable;

/**
 * The {@link Tool} interface represents a function that can be called by a model, an MCP client, a matched sentence or
 * a rule.
 * <p>
 * Tools are registered as OSGi services or provided by a {@link ToolProvider}. They are called through the
 * {@link ToolExecutor}, which validates the inputs and checks {@link ToolPermissions} before calling {@link #call}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public interface Tool extends Identifiable<String> {

    /**
     * Returns the unique identifier of the tool, e.g. {@code item-send-command} or {@code rule:morning}.
     *
     * @return the tool UID
     */
    @Override
    String getUID();

    /**
     * Returns a localized human-readable label that can be used within UIs.
     *
     * @param locale the locale to provide the label for, or {@code null} for the default locale
     * @return the label
     */
    String getLabel(@Nullable Locale locale);

    /**
     * Returns a localized description of what the tool does and when to use it. It is passed to models to help them
     * choose a tool.
     *
     * @param locale the locale to provide the description for, or {@code null} for the default locale
     * @return the description
     */
    String getDescription(@Nullable Locale locale);

    /**
     * Returns the localized inputs of the tool.
     *
     * @param locale the locale to provide the input descriptions for, or {@code null} for the default locale
     * @return the inputs
     */
    List<ToolInput> getInputs(@Nullable Locale locale);

    /**
     * Returns the effect of calling the tool. Defaults to {@link ToolEffect#CHANGE}, so a tool is only treated as
     * read-only if it returns {@link ToolEffect#READ}.
     *
     * @return the effect
     */
    default ToolEffect getEffect() {
        return ToolEffect.CHANGE;
    }

    /**
     * Returns the tags of the tool. Tags are used to select the tools offered to a model, e.g. a small set for a local
     * model.
     *
     * @return the tags
     */
    default Set<String> getTags() {
        return Set.of();
    }

    /**
     * Returns the group of the tool. An administrator chooses for each group who may use its tools.
     *
     * @return the UID of a {@link ToolGroup}, or {@code null} if the tool belongs to the group for all other tools of
     *         its bundle, which nobody can use until an administrator changes that
     */
    default @Nullable String getGroup() {
        return null;
    }

    /**
     * Returns the name under which openHAB stores who may use this tool, so that administrators can choose it for the
     * tool itself with {@link ToolGroupRegistry#setToolAccess}. It has to stay the same when the tool changes, as the
     * tool would otherwise go back to the access of its group. Tools of a group with the same name share the access.
     *
     * @return the name, made of letters, digits, dots, dashes and underscores, or {@code null} if the tool can only
     *         have the access from {@link #getAccess()}
     */
    default @Nullable String getAccessName() {
        return null;
    }

    /**
     * Returns who may use this tool, if an administrator chose that for the tool itself, e.g. in the settings of a
     * rule.
     * It is only used if {@link ToolGroup#hasToolAccess()} is set, and nobody can use the tool while its group is
     * {@link ToolAccess#OFF}.
     *
     * @return the access, or {@code null} to use the one of the group
     */
    default @Nullable ToolAccess getAccess() {
        return null;
    }

    /**
     * Returns localized sentences that call the tool directly, without a model, e.g.
     * {@code play {station} [in the {location}]}.
     * <p>
     * A placeholder such as {@code {station}} is passed as the input with the same name, so the tool needs an input for
     * each placeholder. {@code {location}} only matches a location Item; it is passed as
     * {@link ToolContext#locationItem()}, and also as the {@code location} input if the tool has one. Words in square
     * brackets are optional.
     *
     * @param locale the locale to provide the sentences for, or {@code null} for the default locale
     * @return the sentences, empty if none
     */
    default List<String> getSentences(@Nullable Locale locale) {
        return List.of();
    }

    /**
     * Returns how long a call may take before it is interrupted.
     *
     * @return the timeout, or {@code null} to use the default of the {@link ToolExecutor}
     */
    default @Nullable Duration getTimeout() {
        return null;
    }

    /**
     * Calls the tool.
     * <p>
     * The inputs have already been validated by the {@link ToolExecutor}: all required inputs are present, there are
     * no unknown inputs, and each value has the Java type defined by its {@link ToolInputType}.
     * <p>
     * The call runs on a shared thread pool and is interrupted when it takes longer than {@link #getTimeout()}.
     *
     * @param inputs the input values, keyed by input name
     * @param context the caller and details of the request
     * @return the result as text
     * @throws ToolDeclinedException if the tool does not handle the request, so the next matching sentence can be
     *             tried
     * @throws UnrecoverableToolException if the conversation should end, e.g. because access was denied
     * @throws ToolException if the call failed; the message is returned to the caller, which may retry
     */
    String call(Map<String, Object> inputs, ToolContext context) throws ToolException;
}
