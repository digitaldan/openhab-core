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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.common.registry.ProviderChangeListener;
import org.openhab.core.config.core.ParameterOption;
import org.openhab.core.test.java.JavaTest;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolSource;

import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests for {@link McpClientService} against an MCP server that runs in the test.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class McpClientServiceTest extends JavaTest {

    private static final Map<String, Object> SCHEMA = Map.of("type", "object", "properties",
            Map.of("text", Map.of("type", "string")), "required", List.of("text"));
    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null), null);
    private static final URI CONFIG_URI = URI.create("system:mcpclient");

    private record Request(String path, String authorization) {
    }

    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger getRequests = new AtomicInteger();
    private final McpClientService service = new McpClientService(Duration.ofMillis(200), Duration.ofMillis(100));

    private @NonNullByDefault({}) Server jetty;
    private @Nullable McpSyncServer mcpServer;
    private volatile @Nullable HttpServlet mcpServlet;
    // While down, the server answers all requests with 503 but keeps its port.
    private volatile boolean down;
    private int port;

    @BeforeEach
    public void setUp() throws Exception {
        startMcpServer();
        jetty = new Server();
        ServerConnector connector = new ServerConnector(jetty);
        connector.setHost("127.0.0.1");
        jetty.addConnector(connector);
        ServletContextHandler context = new ServletContextHandler();
        context.addFilter((request, response, chain) -> {
            HttpServletRequest httpRequest = (HttpServletRequest) request;
            requests.add(new Request(httpRequest.getRequestURI(),
                    Objects.requireNonNullElse(httpRequest.getHeader("Authorization"), "")));
            if (down) {
                ((HttpServletResponse) response).setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                return;
            }
            chain.doFilter(request, response);
            // The servlet has registered the stream of a GET request once it returns.
            if ("GET".equals(httpRequest.getMethod())) {
                getRequests.incrementAndGet();
            }
        }, "/*", EnumSet.of(DispatcherType.REQUEST));
        ServletHolder holder = new ServletHolder(new McpServlet());
        holder.setAsyncSupported(true);
        context.addServlet(holder, "/*");
        jetty.setHandler(context);
        jetty.start();
        port = connector.getLocalPort();
    }

    @AfterEach
    public void tearDown() throws Exception {
        service.deactivate();
        stopMcpServer();
        jetty.stop();
    }

    @Test
    public void providesTheToolsOfEnabledServers() throws ToolException {
        service.activate(config(List.of("search=" + url(), "other=" + url()), List.of("search"), List.of()));

        waitForAssert(() -> assertEquals(Set.of("mcp:search:echo", "mcp:search:fail"), uids()));
        Tool echo = tool("mcp:search:echo");
        assertEquals(ToolEffect.READ, echo.getEffect());
        assertEquals(Set.of("external", "mcp:search"), echo.getTags());
        assertFalse(echo.isAdminOnly());
        assertEquals("hello", echo.call(Map.of("text", "hello"), CONTEXT));
        Tool fail = tool("mcp:search:fail");
        assertEquals(ToolEffect.RISKY, fail.getEffect());
        ToolException exception = assertThrows(ToolException.class, () -> fail.call(Map.of("text", "x"), CONTEXT));
        assertEquals("bad input", exception.getMessage());
    }

    @Test
    public void appliesTheServerOptions() {
        service.activate(Map.of("servers", List.of("search=" + url(), "other=" + url()), "enabled",
                List.of("search", "other"), "adminOnly", List.of("search"), "alwaysConfirm", List.of("other")));

        waitForAssert(() -> assertEquals(4, uids().size()));
        Tool search = tool("mcp:search:echo");
        assertTrue(search.isAdminOnly());
        assertEquals(ToolEffect.READ, search.getEffect());
        Tool other = tool("mcp:other:echo");
        assertFalse(other.isAdminOnly());
        assertEquals(ToolEffect.RISKY, other.getEffect());

        for (String param : List.of("enabled", "adminOnly", "alwaysConfirm")) {
            assertEquals(List.of("search", "other"),
                    Objects.requireNonNull(service.getParameterOptions(CONFIG_URI, param, null, null)).stream()
                            .map(ParameterOption::getValue).toList());
        }
        assertNull(service.getParameterOptions(CONFIG_URI, "tokens", null, null));
    }

    @Test
    public void updatesTheToolsWhenTheServerChangesThem() {
        ProviderChangeListener<Tool> listener = addListener();
        service.activate(config(List.of("search=" + url()), List.of("search"), List.of()));
        waitForAssert(() -> assertEquals(Set.of("mcp:search:echo", "mcp:search:fail"), uids()));
        // The server sends tools/list_changed over the stream the client opens with a GET request.
        waitForAssert(() -> assertTrue(getRequests.get() > 0));

        server().addTool(echoTool("added"));
        waitForAssert(() -> assertEquals(Set.of("mcp:search:echo", "mcp:search:fail", "mcp:search:added"), uids()));
        verify(listener).added(eq(service), argThat(tool -> "mcp:search:added".equals(tool.getUID())));

        server().addTool(failTool("Fails with a new description"));
        waitForAssert(() -> assertEquals("Fails with a new description", tool("mcp:search:fail").getDescription(null)));
        verify(listener).updated(eq(service), argThat(tool -> "mcp:search:fail".equals(tool.getUID())),
                argThat(tool -> "mcp:search:fail".equals(tool.getUID())));

        server().removeTool("fail");
        waitForAssert(() -> assertEquals(Set.of("mcp:search:echo", "mcp:search:added"), uids()));
        verify(listener).removed(eq(service), argThat(tool -> "mcp:search:fail".equals(tool.getUID())));
    }

    @Test
    public void connectsOnceTheServerIsUp() {
        down = true;
        service.activate(config(List.of("search=" + url()), List.of("search"), List.of()));
        waitForAssert(() -> assertFalse(requests.isEmpty()));
        assertEquals(Set.of(), uids());

        down = false;

        waitForAssert(() -> assertEquals(Set.of("mcp:search:echo", "mcp:search:fail"), uids()));
    }

    @Test
    public void connectsOnlyToEnabledServers() {
        service.activate(config(List.of("search=" + url(), "other=" + url()), List.of("other"), List.of()));
        waitForAssert(() -> assertEquals(Set.of("mcp:other:echo", "mcp:other:fail"), uids()));

        service.modified(config(List.of("search=" + url(), "other=" + url()), List.of("search", "other"), List.of()));
        waitForAssert(() -> assertEquals(
                Set.of("mcp:other:echo", "mcp:other:fail", "mcp:search:echo", "mcp:search:fail"), uids()));

        service.modified(config(List.of("search=" + url(), "other=" + url()), List.of("search"), List.of()));
        assertEquals(Set.of("mcp:search:echo", "mcp:search:fail"), uids());

        service.modified(config(List.of("other=" + url()), List.of("search", "other"), List.of()));
        assertTrue(uids().stream().noneMatch(uid -> uid.startsWith("mcp:search:")));
        waitForAssert(() -> assertEquals(Set.of("mcp:other:echo", "mcp:other:fail"), uids()));
    }

    @Test
    public void reconnectsWhenTheTokenChanges() {
        service.activate(config(List.of("search=" + url()), List.of("search"), List.of("search=first")));
        waitForAssert(() -> assertEquals(2, uids().size()));
        assertTrue(authorizations().contains("Bearer first"));

        ProviderChangeListener<Tool> listener = addListener();
        requests.clear();
        service.modified(config(List.of("search=" + url()), List.of("search"), List.of("search=second")));

        verify(listener, times(2)).removed(eq(service), any());
        waitForAssert(() -> assertEquals(2, uids().size()));
        assertTrue(authorizations().contains("Bearer second"));
    }

    @Test
    public void sendsEachTokenOnlyToItsServer() {
        service.activate(config(List.of("a=" + url("a"), "b=" + url("b"), "c=" + url("c")), List.of("a", "b", "c"),
                List.of("a=first", "b=second")));

        waitForAssert(() -> assertEquals(6, uids().size()));
        Map<String, Set<String>> authorizationsByPath = requests.stream().collect(
                Collectors.groupingBy(Request::path, Collectors.mapping(Request::authorization, Collectors.toSet())));
        assertEquals(Map.of("/a/mcp", Set.of("Bearer first"), "/b/mcp", Set.of("Bearer second"), "/c/mcp", Set.of("")),
                authorizationsByPath);
    }

    @Test
    public void reconnectsAfterTheServerRestarts() throws Exception {
        service.activate(config(List.of("search=" + url()), List.of("search"), List.of()));
        waitForAssert(() -> assertEquals(2, uids().size()));
        Tool echo = tool("mcp:search:echo");

        down = true;
        waitForAssert(() -> assertEquals(Set.of(), uids()));
        assertThrows(ToolException.class, () -> echo.call(Map.of("text", "hello"), CONTEXT));

        stopMcpServer();
        startMcpServer();
        down = false;
        waitForAssert(() -> assertEquals(2, uids().size()));
        assertEquals("hello", tool("mcp:search:echo").call(Map.of("text", "hello"), CONTEXT));
    }

    @Test
    public void ignoresToolsOfAConnectionThatIsNotCurrent() {
        service.activate(config(List.of("search=" + url()), List.of("search"), List.of()));
        waitForAssert(() -> assertEquals(Set.of("mcp:search:echo", "mcp:search:fail"), uids()));
        McpServerConfig config = new McpServerConfig("search", URI.create(url()), null, true, false, false);
        McpServerConnection disposed = new McpServerConnection(config, service, mock(ScheduledExecutorService.class),
                Runnable::run, Duration.ofMinutes(1), Duration.ofSeconds(1));
        disposed.dispose();

        service.toolsListed(disposed, List.of(McpSchema.Tool.builder("late", SCHEMA).build()));
        service.disconnected(disposed);

        assertEquals(Set.of("mcp:search:echo", "mcp:search:fail"), uids());
    }

    @Test
    public void deactivateRemovesAllTools() {
        service.activate(config(List.of("search=" + url()), List.of("search"), List.of()));
        waitForAssert(() -> assertEquals(2, uids().size()));

        service.deactivate();

        assertEquals(Set.of(), uids());
    }

    private void startMcpServer() {
        HttpServletStreamableServerTransportProvider transport = HttpServletStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(JsonMapper.shared())).mcpEndpoint("/mcp").build();
        mcpServer = McpServer.sync(transport).serverInfo("test", "1.0")
                .capabilities(ServerCapabilities.builder().tools(true).build())
                .tools(echoTool("echo"), failTool("Fails")).build();
        mcpServlet = transport;
    }

    private void stopMcpServer() {
        McpSyncServer mcpServer = this.mcpServer;
        if (mcpServer != null) {
            mcpServer.close();
            this.mcpServer = null;
        }
    }

    private SyncToolSpecification echoTool(String name) {
        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder(name, SCHEMA)
                        .annotations(ToolAnnotations.builder().readOnlyHint(true).build()).build())
                .callHandler((exchange, request) -> CallToolResult.builder()
                        .addTextContent(String.valueOf(request.arguments().get("text"))).build())
                .build();
    }

    private SyncToolSpecification failTool(String description) {
        CallToolResult failure = CallToolResult.builder().addTextContent("bad input").isError(true).build();
        return SyncToolSpecification.builder()
                .tool(McpSchema.Tool.builder("fail", SCHEMA).description(description).build())
                .callHandler((exchange, request) -> failure).build();
    }

    private McpSyncServer server() {
        return Objects.requireNonNull(mcpServer);
    }

    private String url() {
        return "http://127.0.0.1:" + port + "/mcp";
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + "/" + path + "/mcp";
    }

    private List<String> authorizations() {
        return requests.stream().map(Request::authorization).toList();
    }

    private static Map<String, Object> config(List<String> servers, List<String> enabled, List<String> tokens) {
        return Map.of("servers", servers, "enabled", enabled, "tokens", tokens);
    }

    private Set<String> uids() {
        return service.getAll().stream().map(Tool::getUID).collect(Collectors.toSet());
    }

    private Tool tool(String uid) {
        return service.getAll().stream().filter(tool -> uid.equals(tool.getUID())).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private ProviderChangeListener<Tool> addListener() {
        ProviderChangeListener<Tool> listener = mock(ProviderChangeListener.class);
        service.addProviderChangeListener(listener);
        return listener;
    }

    // Passes requests to the current MCP server, so a test can replace the server without giving up the port.
    private class McpServlet extends HttpServlet {

        private static final long serialVersionUID = 1L;

        @Override
        @NonNullByDefault({})
        public void service(ServletRequest request, ServletResponse response) throws ServletException, IOException {
            Objects.requireNonNull(mcpServlet).service(request, response);
        }
    }
}
