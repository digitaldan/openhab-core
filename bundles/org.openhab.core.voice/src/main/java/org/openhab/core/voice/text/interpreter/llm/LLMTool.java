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
package org.openhab.core.voice.text.interpreter.llm;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;

/**
 * The {@link LLMTool} interface represents a programmatic tool
 * designed to be consumed by an LLM.
 *
 * @author Miguel Álvarez Díez - Initial contribution
 * @author Dan Cunningham - Extend Tool
 * @deprecated Use {@link Tool} instead.
 */
@Deprecated(since = "5.3.0")
@NonNullByDefault
public interface LLMTool extends Tool {

    /**
     * Returns a simple string that uniquely identifies this service.
     *
     * @return an id that identifies this service
     */
    @Override
    String getUID();

    /**
     * Returns a localized human-readable label that can be used within UIs.
     *
     * @param locale the locale to provide the label for
     * @return a localized string to be used in UIs
     */
    String getLabel(@Nullable Locale locale);

    /**
     * Returns a short localized human-readable description of the tool.
     *
     * @param locale the locale to provide the label for
     * @return a localized string that shortly describes the tool purpose
     */
    String getShortDescription(@Nullable Locale locale);

    /**
     * Returns a localized human-readable description of the tool.
     *
     * @param locale the locale to provide the label for
     * @return a localized string to be feed to an LLM
     */
    String getDescription(@Nullable Locale locale);

    /**
     * Returns a localized {@link LLMToolParam} list with human-readable descriptions of the tool parameters.
     *
     * @param locale the locale to provide the label for
     * @return localized descriptions of the tool params
     */
    List<LLMToolParam> getParamDescriptions(@Nullable Locale locale);

    /**
     * Invoke the tool implementation.
     *
     * @param params a map of parameter names and values
     * @return the tool result
     * @throws LLMToolException when invocation of the tool implementation failed
     */
    String call(Map<String, Object> params, @Nullable Locale locale) throws LLMToolException;

    @Override
    default List<ToolInput> getInputs(@Nullable Locale locale) {
        return getParamDescriptions(locale).stream().map(param -> {
            ToolInputType type = switch (param.type()) {
                case BOOLEAN -> ToolInputType.BOOLEAN;
                case NUMBER -> ToolInputType.NUMBER;
                case STRING -> ToolInputType.STRING;
            };
            List<String> options = type == ToolInputType.STRING ? param.options() : List.of();
            return new ToolInput(param.name(), type, param.description(), options, param.required(), List.of(), null);
        }).toList();
    }

    @Override
    default String call(Map<String, Object> inputs, ToolContext context) throws ToolException {
        return call(inputs, context.locale());
    }
}
