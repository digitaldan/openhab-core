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

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.Callback;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.auth.client.oauth2.OAuthHttpException;
import org.openhab.core.auth.client.oauth2.OAuthResponseException;
import org.openhab.core.io.net.http.HttpClientFactory;

/**
 * Tests {@link OAuthConnector} against a token endpoint that runs in the test, with a real HTTP client.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
class OAuthConnectorHttpTest {

    private volatile int status = 200;
    private volatile String body = "";
    private volatile boolean challenge;
    // Where the token endpoint redirects to, if set.
    private volatile @Nullable String location;
    private final List<String> requestedPaths = new CopyOnWriteArrayList<>();

    private @NonNullByDefault({}) Server server;
    private @NonNullByDefault({}) String tokenUrl;
    private @NonNullByDefault({}) OAuthConnector connector;

    @BeforeEach
    void setUp() throws Exception {
        server = new Server();
        ServerConnector serverConnector = new ServerConnector(server);
        serverConnector.setHost("127.0.0.1");
        server.addConnector(serverConnector);
        server.setHandler(new Handler.Abstract() {
            @Override
            @NonNullByDefault({})
            public boolean handle(org.eclipse.jetty.server.Request request, Response response, Callback callback) {
                String path = request.getHttpURI().getPath();
                requestedPaths.add(path);
                String location = OAuthConnectorHttpTest.this.location;
                if (location != null && "/token".equals(path)) {
                    response.setStatus(status);
                    response.getHeaders().put(HttpHeader.LOCATION, location);
                    callback.succeeded();
                    return true;
                }
                response.setStatus(location != null ? 200 : status);
                response.getHeaders().put(HttpHeader.CONTENT_TYPE, "application/json");
                if (challenge) {
                    response.getHeaders().put(HttpHeader.WWW_AUTHENTICATE, "Basic realm=\"token\"");
                }
                Content.Sink.write(response, true, body, callback);
                return true;
            }
        });
        server.start();
        tokenUrl = "http://127.0.0.1:" + serverConnector.getLocalPort() + "/token";

        HttpClientFactory httpClientFactory = mock(HttpClientFactory.class);
        when(httpClientFactory.createHttpClient(anyString())).thenAnswer(invocation -> new HttpClient());
        connector = new OAuthConnector(httpClientFactory);
    }

    @AfterEach
    void tearDown() throws Exception {
        server.stop();
    }

    @Test
    void readsTheErrorOfA401WithoutChallenge() {
        status = 401;
        body = "{\"error\":\"invalid_grant\",\"error_description\":\"The refresh token expired.\"}";

        OAuthResponseException exception = assertThrows(OAuthResponseException.class,
                () -> connector.grantTypeRefreshToken(tokenUrl, "refresh", "client", null, null, false));

        assertEquals("invalid_grant", exception.getError());
        assertEquals("The refresh token expired.", exception.getErrorDescription());
    }

    @Test
    void readsTheErrorOfA401WithChallenge() {
        status = 401;
        challenge = true;
        body = "{\"error\":\"invalid_client\"}";

        OAuthResponseException exception = assertThrows(OAuthResponseException.class, () -> connector
                .grantTypeAuthorizationCode(tokenUrl, "code", "client", "secret", "https://cb", true, "verifier"));

        assertEquals("invalid_client", exception.getError());
    }

    @Test
    void treatsNullInAnErrorAsAbsent() {
        status = 400;
        body = "{\"error\":\"invalid_grant\",\"error_description\":null,\"error_uri\":null,\"state\":null}";

        OAuthResponseException exception = assertThrows(OAuthResponseException.class,
                () -> connector.grantTypeRefreshToken(tokenUrl, "refresh", "client", null, null, false));

        assertEquals("invalid_grant", exception.getError());
        assertEquals("", exception.getErrorDescription());
        assertEquals("", exception.getErrorUri());
        assertEquals("", exception.getState());

        body = "{\"error\":null}";
        exception = assertThrows(OAuthResponseException.class,
                () -> connector.grantTypeRefreshToken(tokenUrl, "refresh", "client", null, null, false));
        assertEquals("", exception.getError());
    }

    @ParameterizedTest
    @CsvSource({ "429, {}", "503, unavailable", "400, <html>", "400, ''", "200, <html>" })
    void reportsTheStatusOfAnAnswerWithoutTokensOrError(int status, String body) {
        this.status = status;
        this.body = body;

        OAuthHttpException exception = assertThrows(OAuthHttpException.class,
                () -> connector.grantTypeRefreshToken(tokenUrl, "refresh", "client", null, null, false));

        assertEquals(status, exception.getStatusCode());
    }

    @ParameterizedTest
    @ValueSource(ints = { 301, 302, 303, 307, 308 })
    void doesNotFollowARedirect(int status) {
        this.status = status;
        location = tokenUrl.replace("/token", "/elsewhere");
        body = "{\"access_token\":\"token\",\"token_type\":\"Bearer\"}";

        OAuthHttpException exception = assertThrows(OAuthHttpException.class, () -> connector
                .grantTypeAuthorizationCode(tokenUrl, "code", "client", "secret", "https://cb", false, "verifier"));

        assertEquals(status, exception.getStatusCode());
        assertEquals(List.of("/token"), requestedPaths);
    }

    @Test
    void leavesTheAnswerOutOfTheErrorForUnreadableTokens() {
        body = "{\"access_token\":\"secret-access\",\"refresh_token\":\"secret-refresh\"";

        OAuthHttpException exception = assertThrows(OAuthHttpException.class,
                () -> connector.grantTypeRefreshToken(tokenUrl, "refresh", "client", null, null, false));

        assertEquals(200, exception.getStatusCode());
        for (Throwable t = exception; t != null; t = t.getCause()) {
            assertFalse(String.valueOf(t.getMessage()).contains("secret"), t.getClass().getName());
        }
    }

    @Test
    void readsTheTokens() throws Exception {
        body = "{\"access_token\":\"token\",\"token_type\":\"Bearer\",\"expires_in\":60,\"refresh_token\":\"refresh\"}";

        assertEquals("token",
                connector.grantTypeRefreshToken(tokenUrl, "refresh", "client", null, null, false).getAccessToken());
    }
}
