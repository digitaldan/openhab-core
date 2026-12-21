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
package org.openhab.core.auth.oauth2client.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.http.HttpStatus;
import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.util.BufferUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.openhab.core.io.net.http.HttpClientFactory;

/**
 * Tests the authorization code grant of {@link OAuthClientServiceImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@SuppressWarnings("null") // Mockito APIs are not null-annotated; this avoids false positives in tests.
class OAuthClientServiceImplTest {

    private static final String REDIRECT_URI = "https://openhab.example.com/callback";

    private final HttpClientFactory httpClientFactory = mock(HttpClientFactory.class);
    private final HttpClient httpClient = mock(HttpClient.class);
    private final Request request = mock(Request.class, Mockito.RETURNS_SELF);
    private final ContentResponse response = mock(ContentResponse.class);
    private final OAuthStoreHandler storeHandler = mock(OAuthStoreHandler.class);

    private @NonNullByDefault({}) OAuthClientServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        when(httpClientFactory.createHttpClient(anyString())).thenReturn(httpClient);
        when(httpClient.isStarted()).thenReturn(true);
        when(httpClient.getProtocolHandlers()).thenReturn(new HttpClient().getProtocolHandlers());
        when(httpClient.newRequest(anyString())).thenReturn(request);
        when(request.send()).thenReturn(response);
        when(response.getStatus()).thenReturn(HttpStatus.OK_200);
        when(response.getContentAsString()).thenReturn("{\"access_token\":\"token\",\"token_type\":\"Bearer\"}");
        service = OAuthClientServiceImpl.createInstance("handle", storeHandler, httpClientFactory,
                new PersistedParams("handle", "https://auth.example.com/token", "https://auth.example.com/authorize",
                        "client", null, "read", false, 10, null));
    }

    @Test
    void sendsTheCodeVerifierOfTheChallenge() throws Exception {
        Map<String, String> query = query(service.getAuthorizationUrlWithPkce(REDIRECT_URI, null, "state",
                Map.of("resource", "https://mcp.example.com/mcp")));

        assertEquals("code", query.get("response_type"));
        assertEquals("client", query.get("client_id"));
        assertEquals("state", query.get("state"));
        assertEquals(REDIRECT_URI, query.get("redirect_uri"));
        assertEquals("read", query.get("scope"));
        assertEquals("S256", query.get("code_challenge_method"));
        assertEquals("https://mcp.example.com/mcp", query.get("resource"));

        service.getAccessTokenResponseByAuthorizationCode("code", REDIRECT_URI);

        Map<String, String> body = tokenRequestBody();
        assertEquals("authorization_code", body.get("grant_type"));
        assertEquals("code", body.get("code"));
        String verifier = body.get("code_verifier");
        assertNotNull(verifier);
        assertTrue(verifier.matches("[A-Za-z0-9_-]{43}"), verifier);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        assertEquals(challenge, query.get("code_challenge"));
    }

    @Test
    void createsANewVerifierForEachUrl() throws Exception {
        String first = query(service.getAuthorizationUrlWithPkce(REDIRECT_URI, null, null, Map.of()))
                .get("code_challenge");
        String second = query(service.getAuthorizationUrlWithPkce(REDIRECT_URI, null, null, Map.of()))
                .get("code_challenge");

        assertNotEquals(first, second);
    }

    @Test
    void sendsNoVerifierAfterAnUrlWithoutPkce() throws Exception {
        service.getAuthorizationUrlWithPkce(REDIRECT_URI, null, null, Map.of());
        Map<String, String> query = query(service.getAuthorizationUrl(REDIRECT_URI, null, null));

        assertFalse(query.containsKey("code_challenge"));

        service.getAccessTokenResponseByAuthorizationCode("code", REDIRECT_URI);

        assertFalse(tokenRequestBody().containsKey("code_verifier"));
    }

    @Test
    void refusesExtraParametersThatRepeatAParameter() {
        assertThrows(IllegalArgumentException.class,
                () -> service.getAuthorizationUrlWithPkce(REDIRECT_URI, null, null, Map.of("state", "other")));
        assertThrows(IllegalArgumentException.class, () -> service.getAuthorizationUrlWithPkce(REDIRECT_URI, null, null,
                Map.of("code_challenge_method", "plain")));
    }

    private Map<String, String> tokenRequestBody() {
        ArgumentCaptor<Request.Content> content = ArgumentCaptor.forClass(Request.Content.class);
        verify(request).body(content.capture());
        Content.Chunk chunk = content.getValue().read();
        String body = BufferUtil.toString(chunk.getByteBuffer(), StandardCharsets.UTF_8);
        chunk.release();
        return parameters(body);
    }

    private static Map<String, String> query(String url) {
        return parameters(URI.create(url).getRawQuery());
    }

    private static Map<String, String> parameters(String text) {
        Map<String, String> parameters = new HashMap<>();
        for (String parameter : text.split("&")) {
            String[] parts = parameter.split("=", 2);
            assertNull(parameters.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(parts[1], StandardCharsets.UTF_8)), parameter);
        }
        return parameters;
    }
}
