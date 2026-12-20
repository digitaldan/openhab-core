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

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.ThreadPoolManager;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.config.core.ConfigOptionProvider;
import org.openhab.core.config.core.ConfigurableService;
import org.openhab.core.config.core.ParameterOption;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolProvider;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Modified;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.modelcontextprotocol.spec.McpSchema;

/**
 * The {@link McpClientService} connects to the configured MCP servers and provides their tools to the
 * {@link org.openhab.core.tool.ToolRegistry}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = { ToolProvider.class, ConfigOptionProvider.class }, immediate = true, //
        configurationPid = McpClientService.CONFIGURATION_PID, //
        property = Constants.SERVICE_PID + "=" + McpClientService.CONFIGURATION_PID)
@ConfigurableService(category = "system", label = "MCP Client", description_uri = McpClientService.CONFIG_URI)
public class McpClientService extends AbstractProvider<Tool>
        implements ToolProvider, ConfigOptionProvider, McpServerConnection.Listener {

    public static final String CONFIGURATION_PID = "org.openhab.mcpclient";
    static final String CONFIG_URI = "system:mcpclient";
    static final String KEY_SERVERS = "servers";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_ADMIN_ONLY = "adminOnly";
    static final String KEY_ALWAYS_CONFIRM = "alwaysConfirm";
    static final String KEY_TOKENS = "tokens";

    private static final Pattern SERVER_ID = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern IPV4_LOOPBACK = Pattern.compile("127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
    private static final Set<String> SERVER_OPTION_KEYS = Set.of(KEY_ENABLED, KEY_ADMIN_ONLY, KEY_ALWAYS_CONFIRM);
    private static final String THREAD_POOL_NAME = "mcp-client";
    private static final Duration PING_INTERVAL = Duration.ofMinutes(1);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

    private final Logger logger = LoggerFactory.getLogger(McpClientService.class);

    private final ScheduledExecutorService scheduler = ThreadPoolManager.getScheduledPool(THREAD_POOL_NAME);
    private final ExecutorService httpExecutor = ThreadPoolManager.getPool(THREAD_POOL_NAME + "-http");
    private final Duration pingInterval;
    private final Duration retryDelay;

    private final Map<String, McpServerConnection> connections = new HashMap<>();
    private final Map<String, McpTool> tools = new ConcurrentHashMap<>();
    private volatile List<McpServerConfig> servers = List.of();

    public McpClientService() {
        this(PING_INTERVAL, RETRY_DELAY);
    }

    McpClientService(Duration pingInterval, Duration retryDelay) {
        this.pingInterval = pingInterval;
        this.retryDelay = retryDelay;
    }

    @Activate
    protected void activate(Map<String, Object> config) {
        modified(config);
    }

    @Modified
    protected synchronized void modified(Map<String, Object> config) {
        List<McpServerConfig> servers = parseServers(config);
        this.servers = servers;
        Map<String, McpServerConfig> enabledServers = new LinkedHashMap<>();
        servers.stream().filter(McpServerConfig::enabled).forEach(server -> enabledServers.put(server.id(), server));

        Iterator<McpServerConnection> iterator = connections.values().iterator();
        while (iterator.hasNext()) {
            McpServerConnection connection = iterator.next();
            if (!connection.getConfig().equals(enabledServers.get(connection.getId()))) {
                iterator.remove();
                connection.dispose();
                removeTools(connection.getId());
            }
        }
        for (McpServerConfig server : enabledServers.values()) {
            if (!connections.containsKey(server.id())) {
                if (server.token() != null && sendsTokenUnencrypted(server.url())) {
                    logger.warn("The access token of MCP server '{}' is sent unencrypted, as its URL uses http and "
                            + "a host other than this machine", server.id());
                }
                McpServerConnection connection = new McpServerConnection(server, this, scheduler, httpExecutor,
                        pingInterval, retryDelay);
                connections.put(server.id(), connection);
                connection.start();
            }
        }
    }

    @Deactivate
    protected synchronized void deactivate() {
        connections.values().forEach(connection -> {
            connection.dispose();
            removeTools(connection.getId());
        });
        connections.clear();
    }

    @Override
    public Collection<Tool> getAll() {
        return List.copyOf(tools.values());
    }

    // Listeners are notified while holding the lock, so that a late tool list cannot add tools of a removed server.
    @Override
    public synchronized void toolsListed(McpServerConnection connection, List<McpSchema.Tool> definitions) {
        if (!connection.equals(connections.get(connection.getId()))) {
            return;
        }
        Map<String, McpTool> newTools = new LinkedHashMap<>();
        for (McpSchema.Tool definition : definitions) {
            try {
                McpTool tool = new McpTool(connection, definition);
                newTools.put(tool.getUID(), tool);
            } catch (RuntimeException e) {
                logger.warn("Ignoring tool '{}' of MCP server '{}': {}", definition.name(), connection.getId(),
                        e.getMessage());
            }
        }
        toolsOf(connection.getId()).stream().filter(tool -> !newTools.containsKey(tool.getUID())).forEach(tool -> {
            tools.remove(tool.getUID());
            notifyListenersAboutRemovedElement(tool);
        });
        for (McpTool tool : newTools.values()) {
            McpTool oldTool = tools.get(tool.getUID());
            if (oldTool == null) {
                tools.put(tool.getUID(), tool);
                notifyListenersAboutAddedElement(tool);
            } else if (!oldTool.getDefinition().equals(tool.getDefinition())) {
                tools.put(tool.getUID(), tool);
                notifyListenersAboutUpdatedElement(oldTool, tool);
            }
        }
        logger.debug("MCP server '{}' provides {} tools", connection.getId(), newTools.size());
    }

    @Override
    public synchronized void disconnected(McpServerConnection connection) {
        if (connection.equals(connections.get(connection.getId()))) {
            removeTools(connection.getId());
        }
    }

    @Override
    public @Nullable Collection<ParameterOption> getParameterOptions(URI uri, String param, @Nullable String context,
            @Nullable Locale locale) {
        if (CONFIG_URI.equals(uri.toString()) && SERVER_OPTION_KEYS.contains(param)) {
            return servers.stream().map(server -> new ParameterOption(server.id(), server.id())).toList();
        }
        return null;
    }

    /**
     * Creates the server configurations from the service configuration. Servers are listed as {@code id=URL}
     * entries and tokens as {@code id=token} entries. The ids of the servers to connect to, of the admin only servers
     * and of the servers whose tools always need confirmation are given in separate lists. Invalid server entries are
     * logged and skipped.
     *
     * @param config the service configuration
     * @return the servers, in the order they are listed
     */
    List<McpServerConfig> parseServers(Map<String, ?> config) {
        Set<String> enabled = Set.copyOf(values(config.get(KEY_ENABLED)));
        Set<String> adminOnly = Set.copyOf(values(config.get(KEY_ADMIN_ONLY)));
        Set<String> alwaysConfirm = Set.copyOf(values(config.get(KEY_ALWAYS_CONFIRM)));
        Map<String, String> tokens = new HashMap<>();
        for (String entry : values(config.get(KEY_TOKENS))) {
            String[] parts = entry.split("=", 2);
            if (parts.length == 2 && !parts[1].isBlank()) {
                tokens.put(parts[0].trim(), parts[1].trim());
            } else {
                logger.warn("Ignoring an MCP server access token that is not given as id=token");
            }
        }

        Map<String, McpServerConfig> servers = new LinkedHashMap<>();
        for (String entry : values(config.get(KEY_SERVERS))) {
            String[] parts = entry.split("=", 2);
            String id = parts[0].trim();
            if (parts.length != 2 || !SERVER_ID.matcher(id).matches()) {
                logger.warn("Ignoring MCP server '{}', as it is not given as id=URL with an id of letters, digits, "
                        + "_ and -", id);
                continue;
            }
            URI url = parseUrl(parts[1].trim());
            if (url == null) {
                logger.warn("Ignoring MCP server '{}', as its URL is not a valid http or https URL", id);
            } else if (servers.containsKey(id)) {
                logger.warn("Ignoring the second MCP server with id '{}'", id);
            } else {
                servers.put(id, new McpServerConfig(id, url, tokens.get(id), enabled.contains(id),
                        adminOnly.contains(id), alwaysConfirm.contains(id)));
            }
        }
        return List.copyOf(servers.values());
    }

    private void removeTools(String serverId) {
        toolsOf(serverId).forEach(tool -> {
            tools.remove(tool.getUID());
            notifyListenersAboutRemovedElement(tool);
        });
    }

    private List<McpTool> toolsOf(String serverId) {
        return tools.values().stream().filter(tool -> tool.getServerId().equals(serverId)).toList();
    }

    private static @Nullable URI parseUrl(String text) {
        try {
            URI url = new URI(text);
            String scheme = url.getScheme();
            if (scheme != null && Set.of("http", "https").contains(scheme.toLowerCase(Locale.ROOT))
                    && url.getHost() != null) {
                return url;
            }
        } catch (URISyntaxException e) {
            return null;
        }
        return null;
    }

    private static boolean sendsTokenUnencrypted(URI url) {
        String host = String.valueOf(url.getHost()).toLowerCase(Locale.ROOT);
        boolean loopback = "localhost".equals(host) || "[::1]".equals(host) || "[0:0:0:0:0:0:0:1]".equals(host)
                || IPV4_LOOPBACK.matcher(host).matches();
        return "http".equalsIgnoreCase(url.getScheme()) && !loopback;
    }

    private static List<String> values(@Nullable Object value) {
        Iterable<?> items;
        if (value instanceof Iterable<?> iterable) {
            items = iterable;
        } else if (value instanceof Object[] array) {
            items = Arrays.asList(array);
        } else if (value instanceof String text) {
            items = Arrays.asList(text.split(","));
        } else {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (Object item : items) {
            String text = item == null ? "" : item.toString().trim();
            if (!text.isEmpty()) {
                values.add(text);
            }
        }
        return values;
    }
}
