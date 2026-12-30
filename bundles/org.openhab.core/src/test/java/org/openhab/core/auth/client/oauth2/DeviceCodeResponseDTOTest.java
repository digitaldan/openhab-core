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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link DeviceCodeResponseDTO}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class DeviceCodeResponseDTOTest {

    @Test
    public void testToStringLeavesCodesOut() {
        DeviceCodeResponseDTO response = new DeviceCodeResponseDTO();
        response.setDeviceCode("secret-device");
        response.setUserCode("secret-user");
        response.setVerificationUri("https://example.com/device");
        response.setVerificationUriComplete("https://example.com/device?user_code=secret-user");
        response.setExpiresIn(123);
        response.setInterval(4L);
        response.setCreatedOn(Instant.parse("2026-01-02T03:04:05Z"));

        String text = response.toString();
        assertFalse(text.contains("secret"), text);
        assertEquals("DeviceCodeResponseDTO [deviceCode=<hidden>, expiresIn=123, interval=4, userCode=<hidden>, "
                + "verificationUri=https://example.com/device, verificationUriComplete=<hidden>, "
                + "createdOn=2026-01-02T03:04:05Z]", text);

        // the codes themselves are unchanged
        assertEquals("secret-device", response.getDeviceCode());
        assertEquals("secret-user", response.getUserCode());
        assertEquals("https://example.com/device?user_code=secret-user", response.getVerificationUriComplete());
    }

    @Test
    public void testToStringTellsWhichCodesAreMissing() {
        assertEquals(
                "DeviceCodeResponseDTO [deviceCode=null, expiresIn=0, interval=null, userCode=null, "
                        + "verificationUri=null, verificationUriComplete=null, createdOn=null]",
                new DeviceCodeResponseDTO().toString());
    }
}
