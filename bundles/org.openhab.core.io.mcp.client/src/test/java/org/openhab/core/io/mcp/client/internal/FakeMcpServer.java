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

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@link FakeMcpServer} is a minimal MCP server for tests. It answers each request with a single JSON response,
 * so tests can make it send answers that a real server would not, e.g. errors or endless pages.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
class FakeMcpServer {

    /**
     * The {@link RpcError} record is an answer with a JSON-RPC error.
     *
     * @param code the error code
     * @param message the error message
     */
    record RpcError(int code, String message) {
    }

    /**
     * The {@link HttpStatus} record is an answer with an HTTP status and no JSON-RPC response.
     *
     * @param status the HTTP status
     */
    record HttpStatus(int status) {
    }

    private static final String SESSION_HEADER = "Mcp-Session-Id";

    private final Server jetty = new Server();
    private final ServerConnector connector = new ServerConnector(jetty);
    private final AtomicInteger sessionCounter = new AtomicInteger();
    private final List<String> methods = new CopyOnWriteArrayList<>();
    private volatile @Nullable String session;
    private volatile boolean down;
    private volatile Function<@Nullable String, Object> toolsList = cursor -> page(List.of(tool("echo")), null);
    private volatile Supplier<Object> ping = Map::of;

    /**
     * Starts the server on a free port.
     *
     * @throws Exception if the server cannot be started
     */
    void start() throws Exception {
        connector.setHost("127.0.0.1");
        jetty.addConnector(connector);
        ServletContextHandler context = new ServletContextHandler();
        context.addServlet(new ServletHolder(new McpServlet()), "/*");
        jetty.setHandler(context);
        jetty.start();
    }

    /**
     * Stops the server.
     *
     * @throws Exception if the server cannot be stopped
     */
    void stop() throws Exception {
        jetty.stop();
    }

    /**
     * Returns the URL of the MCP endpoint.
     *
     * @return the URL
     */
    String url() {
        return "http://127.0.0.1:" + connector.getLocalPort() + "/mcp";
    }

    /**
     * Sets whether the server answers all requests with 503.
     *
     * @param down whether the server is down
     */
    void setDown(boolean down) {
        this.down = down;
    }

    /**
     * Sets the answer to tools/list requests.
     *
     * @param toolsList the function that returns the answer for a cursor, e.g. a {@link #page}
     */
    void setToolsList(Function<@Nullable String, Object> toolsList) {
        this.toolsList = toolsList;
    }

    /**
     * Sets the answer to ping requests.
     *
     * @param ping the supplier of the answer
     */
    void setPing(Supplier<Object> ping) {
        this.ping = ping;
    }

    /**
     * Forgets the current session, as a server does when it restarts.
     */
    void forgetSession() {
        session = null;
    }

    /**
     * Returns how often the server received a request or notification with the given method.
     *
     * @param method the method, e.g. {@code tools/list}
     * @return the number of requests
     */
    long count(String method) {
        return methods.stream().filter(method::equals).count();
    }

    /**
     * Creates a page of tools.
     *
     * @param tools the tools, e.g. created by {@link #tool}
     * @param nextCursor the cursor of the next page, or {@code null} if this is the last page
     * @return the page
     */
    static Map<String, Object> page(List<Map<String, Object>> tools, @Nullable String nextCursor) {
        Map<String, Object> page = new HashMap<>();
        page.put("tools", tools);
        if (nextCursor != null) {
            page.put("nextCursor", nextCursor);
        }
        return page;
    }

    /**
     * Creates a tool without inputs.
     *
     * @param name the tool name
     * @return the tool
     */
    static Map<String, Object> tool(String name) {
        return Map.of("name", name, "inputSchema", Map.of("type", "object"));
    }

    private class McpServlet extends HttpServlet {

        private static final long serialVersionUID = 1L;

        @Override
        @NonNullByDefault({})
        protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
            Map<?, ?> message = JsonMapper.shared().readValue(request.getInputStream(), Map.class);
            String method = String.valueOf(message.get("method"));
            methods.add(method);
            Object id = message.get("id");
            Map<?, ?> params = message.get("params") instanceof Map<?, ?> map ? map : Map.of();
            if (down) {
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                return;
            } else if (id == null) {
                response.setStatus(HttpServletResponse.SC_ACCEPTED);
                return;
            }

            Object answer;
            if ("initialize".equals(method)) {
                String newSession = "session-" + sessionCounter.incrementAndGet();
                session = newSession;
                response.setHeader(SESSION_HEADER, newSession);
                answer = Map.of("protocolVersion", String.valueOf(params.get("protocolVersion")), "capabilities",
                        Map.of("tools", Map.of("listChanged", true)), "serverInfo",
                        Map.of("name", "fake", "version", "1.0"));
            } else if (!Objects.equals(session, request.getHeader(SESSION_HEADER))) {
                answer = new HttpStatus(HttpServletResponse.SC_NOT_FOUND);
            } else if ("tools/list".equals(method)) {
                Object cursor = params.get("cursor");
                answer = toolsList.apply(cursor == null ? null : cursor.toString());
            } else if ("ping".equals(method)) {
                answer = ping.get();
            } else {
                answer = new RpcError(-32601, "Method not found");
            }

            if (answer instanceof HttpStatus status) {
                response.setStatus(status.status());
                return;
            }
            Map<String, Object> reply = new HashMap<>();
            reply.put("jsonrpc", "2.0");
            reply.put("id", id);
            if (answer instanceof RpcError error) {
                reply.put("error", Map.of("code", error.code(), "message", error.message()));
            } else {
                reply.put("result", answer);
            }
            response.setContentType("application/json");
            response.getWriter().write(JsonMapper.shared().writeValueAsString(reply));
        }

        @Override
        @NonNullByDefault({})
        protected void doGet(HttpServletRequest request, HttpServletResponse response) {
            response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
        }

        @Override
        @NonNullByDefault({})
        protected void doDelete(HttpServletRequest request, HttpServletResponse response) {
            response.setStatus(HttpServletResponse.SC_OK);
        }
    }
}
