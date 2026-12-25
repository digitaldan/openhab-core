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
package org.openhab.core.io.mcp.client.internal;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolSchemas;

import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@link McpTool} is a {@link Tool} that calls a tool of an MCP server.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
class McpTool implements Tool {

    /** The tag of all tools that come from MCP servers. */
    static final String TAG = "external";

    /** The prefix of the tag with the server id, e.g. {@code mcp:search}. */
    static final String SERVER_TAG_PREFIX = "mcp:";

    /** The maximum length of the text returned by a tool call. */
    static final int MAX_RESULT_LENGTH = 32_000;

    private static final String TRUNCATED = "\n[truncated]";

    // A little longer than the request timeout of the client, so the client fails the call first.
    private static final Duration TIMEOUT = McpServerConnection.REQUEST_TIMEOUT.plusSeconds(5);

    private final McpServerConnection connection;
    private final McpSchema.Tool definition;
    private final String uid;
    private final String label;
    private final List<ToolInput> inputs;
    private final ToolEffect effect;
    private final boolean shared;
    private final Set<String> tags;

    /**
     * Creates a tool.
     *
     * @param connection the connection to the server that provides the tool
     * @param definition the tool as listed by the server
     */
    McpTool(McpServerConnection connection, McpSchema.Tool definition) {
        this.connection = connection;
        this.definition = definition;
        this.uid = "mcp:" + connection.getId() + ":" + definition.name();
        this.label = label(definition);
        this.inputs = ToolSchemas.fromJsonSchema(definition.inputSchema());
        McpServerConfig config = connection.getConfig();
        this.effect = config.alwaysConfirm() ? ToolEffect.RISKY : effect(definition.annotations());
        this.shared = config.shared();
        this.tags = Set.of(TAG, SERVER_TAG_PREFIX + connection.getId());
    }

    /**
     * Returns the id of the server that provides the tool.
     *
     * @return the server id
     */
    String getServerId() {
        return connection.getId();
    }

    /**
     * Returns the tool as listed by the server.
     *
     * @return the tool definition
     */
    McpSchema.Tool getDefinition() {
        return definition;
    }

    @Override
    public String getUID() {
        return uid;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return label;
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        String description = definition.description();
        return description == null ? "" : description;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return inputs;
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
        return shared ? ToolAccess.LIMITED : ToolAccess.FULL;
    }

    @Override
    public @Nullable Duration getTimeout() {
        return TIMEOUT;
    }

    @Override
    public String call(Map<String, Object> inputs, ToolContext context) throws ToolException {
        return resultText(connection.callTool(definition.name(), inputs));
    }

    /**
     * Returns the effect of a tool with the given annotations. As in MCP, a tool is risky unless it is marked as
     * read-only or explicitly marked as not destructive.
     *
     * @param annotations the tool annotations, or {@code null} if the server sent none
     * @return the effect
     */
    static ToolEffect effect(@Nullable ToolAnnotations annotations) {
        if (annotations == null) {
            return ToolEffect.RISKY;
        } else if (Boolean.TRUE.equals(annotations.readOnlyHint())) {
            return ToolEffect.READ;
        } else if (Boolean.FALSE.equals(annotations.destructiveHint())) {
            return ToolEffect.CHANGE;
        }
        return ToolEffect.RISKY;
    }

    /**
     * Returns the text of a tool result, with its text content joined by line breaks. Other content, such as images,
     * is left out. If there is no text, the structured content is returned as JSON. Text longer than
     * {@value #MAX_RESULT_LENGTH} characters is truncated.
     *
     * @param result the result of the tool call
     * @return the text
     * @throws ToolException if the server reports that the call failed
     */
    static String resultText(CallToolResult result) throws ToolException {
        String text = result.content().stream().flatMap(
                content -> content instanceof TextContent textContent ? Stream.of(textContent.text()) : Stream.empty())
                .collect(Collectors.joining("\n"));
        @Nullable
        Object structuredContent = result.structuredContent();
        if (text.isBlank() && structuredContent != null) {
            text = JsonMapper.shared().writeValueAsString(structuredContent);
        }
        text = truncate(text);
        if (Boolean.TRUE.equals(result.isError())) {
            throw new ToolException(text.isBlank() ? "The tool failed without giving a reason." : text);
        }
        return text;
    }

    private static String truncate(String text) {
        if (text.length() <= MAX_RESULT_LENGTH) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(MAX_RESULT_LENGTH - 1)) ? MAX_RESULT_LENGTH - 1
                : MAX_RESULT_LENGTH;
        return text.substring(0, end) + TRUNCATED;
    }

    private static String label(McpSchema.Tool definition) {
        String title = definition.title();
        ToolAnnotations annotations = definition.annotations();
        if ((title == null || title.isBlank()) && annotations != null) {
            title = annotations.title();
        }
        return title == null || title.isBlank() ? definition.name() : title;
    }
}
