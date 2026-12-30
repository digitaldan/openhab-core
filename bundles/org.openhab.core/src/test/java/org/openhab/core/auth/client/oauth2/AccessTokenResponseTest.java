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
package org.openhab.core.auth.client.oauth2;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

import com.google.gson.Gson;

/**
 * @author Gary Tse - Initial contribution
 */
@NonNullByDefault
public class AccessTokenResponseTest {

    @Test
    public void testTokenExpired() {
        AccessTokenResponse token = new AccessTokenResponse();

        // token created 20 seconds ago
        Instant someTimeAgo = Instant.now().minusSeconds(20);
        token.setCreatedOn(someTimeAgo);

        // token only has a life time of 10 seconds
        token.setExpiresIn(10);

        assertTrue(token.isExpired(Instant.now(), 0), "Token should have been expired");
    }

    @Test
    public void testTokenExpiredDueToBuffer() {
        AccessTokenResponse token = new AccessTokenResponse();

        // token created 20 seconds ago
        Instant someTimeAgo = Instant.now().minusSeconds(20);
        token.setCreatedOn(someTimeAgo);

        // token only has a life time of 30 seconds
        token.setExpiresIn(30);

        assertTrue(token.isExpired(Instant.now(), 15), "Token should have been expired due to buffer");
    }

    @Test
    public void testTokenNotExpired() {
        AccessTokenResponse token = new AccessTokenResponse();
        // A token created now
        token.setCreatedOn(Instant.now());

        // token has life time of 1 minute
        token.setExpiresIn(60);

        assertFalse(token.isExpired(Instant.now(), 0), "Token should not be expired");
    }

    @Test
    public void testTokenNotExpiredEvenWithBuffer() {
        AccessTokenResponse token = new AccessTokenResponse();

        // token created 20 seconds ago
        Instant someTimeAgo = Instant.now().minusSeconds(20);
        token.setCreatedOn(someTimeAgo);

        // token has a life time of 60 seconds
        token.setExpiresIn(60);

        assertFalse(token.isExpired(Instant.now(), 10), "Token should not have been expired even due to buffer");
    }

    @Test
    public void testToStringLeavesTokensAndExtraFieldsOut() {
        AccessTokenResponse token = new AccessTokenResponse();
        token.setAccessToken("secret-access");
        token.setRefreshToken("secret-refresh");
        token.setExtraFields(Map.of("id_token", "secret-id", "secret-name", "value"));
        token.setTokenType("Bearer");
        token.setExpiresIn(123);
        token.setScope("read write");
        token.setState("some-state");
        token.setCreatedOn(Instant.parse("2026-01-02T03:04:05Z"));

        String text = token.toString();
        assertFalse(text.contains("secret"), text);
        assertEquals(
                "AccessTokenResponse [accessToken=<hidden>, tokenType=Bearer, expiresIn=123, refreshToken=<hidden>, "
                        + "scope=read write, state=some-state, createdOn=2026-01-02T03:04:05Z, extraFieldCount=2]",
                text);

        // the tokens themselves are unchanged
        assertEquals("secret-access", token.getAccessToken());
        assertEquals("secret-refresh", token.getRefreshToken());
        assertEquals("secret-id", token.getExtraFields().get("id_token"));
    }

    @Test
    public void testToStringTellsWhichTokensAreMissing() {
        assertEquals(
                "AccessTokenResponse [accessToken=null, tokenType=null, expiresIn=0, refreshToken=null, "
                        + "scope=null, state=null, createdOn=null, extraFieldCount=0]",
                new AccessTokenResponse().toString());
    }

    @Test
    public void testToStringOfResponseStoredWithoutExtraFields() {
        AccessTokenResponse token = new Gson().fromJson("{\"accessToken\": \"secret-access\", \"extraFields\": null}",
                AccessTokenResponse.class);

        assertNotNull(token);
        assertEquals("AccessTokenResponse [accessToken=<hidden>, tokenType=null, expiresIn=0, refreshToken=null, "
                + "scope=null, state=null, createdOn=null, extraFieldCount=0]", token.toString());
    }
}
