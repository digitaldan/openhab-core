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

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link McpServerConfig} and for reading it from the configuration of the {@link McpClientService}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class McpServerConfigTest {

    private final McpClientService service = new McpClientService();

    @Test
    public void parsesServersTokensAndEnabledFlags() {
        List<McpServerConfig> servers = service.parseServers(Map.of("servers",
                List.of("search=http://127.0.0.1:3000/mcp", " weather = https://example.com/mcp?key=1 "), "enabled",
                List.of("weather"), "tokens", List.of("weather=secret=with=equals")));

        assertEquals(List.of(
                new McpServerConfig("search", URI.create("http://127.0.0.1:3000/mcp"), null, false, false, false),
                new McpServerConfig("weather", URI.create("https://example.com/mcp?key=1"), "secret=with=equals", true,
                        false, false)),
                servers);
    }

    @Test
    public void parsesAdminOnlyAndAlwaysConfirmFlags() {
        List<McpServerConfig> servers = service.parseServers(Map.of("servers",
                List.of("a=http://localhost/a", "b=http://localhost/b", "c=http://localhost/c"), "enabled",
                List.of("a", "b", "c"), "adminOnly", List.of("a", "c"), "alwaysConfirm", List.of("b", "c", "unknown")));

        assertEquals(List.of(new McpServerConfig("a", URI.create("http://localhost/a"), null, true, true, false),
                new McpServerConfig("b", URI.create("http://localhost/b"), null, true, false, true),
                new McpServerConfig("c", URI.create("http://localhost/c"), null, true, true, true)), servers);
    }

    @Test
    public void parsesCommaSeparatedText() {
        List<McpServerConfig> servers = service.parseServers(Map.of("servers",
                "a=http://localhost/a, b=http://localhost/b", "enabled", "b", "tokens", "a=token", "adminOnly", "a,b"));

        assertEquals(List.of(new McpServerConfig("a", URI.create("http://localhost/a"), "token", false, true, false),
                new McpServerConfig("b", URI.create("http://localhost/b"), null, true, true, false)), servers);
    }

    @Test
    public void skipsInvalidServers() {
        List<McpServerConfig> servers = service.parseServers(Map.of("servers",
                List.of("no-url", "bad id=http://localhost/mcp", "ftp=ftp://localhost/mcp", "relative=/mcp",
                        "broken=http://local host/", "ok=http://localhost/mcp", "ok=http://localhost/other"),
                "enabled", List.of("ok", "unknown")));

        assertEquals(List.of(new McpServerConfig("ok", URI.create("http://localhost/mcp"), null, true, false, false)),
                servers);
    }

    @Test
    public void returnsNoServersForAnEmptyConfiguration() {
        assertEquals(List.of(), service.parseServers(Map.of()));
    }

    @Test
    public void toStringHidesTheToken() {
        String text = new McpServerConfig("search", URI.create("http://localhost/mcp"), "secret", true, false, false)
                .toString();

        assertFalse(text.contains("secret"));
        assertTrue(text.contains("search"));
    }
}
