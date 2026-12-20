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
package org.openhab.core.tool;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * Utility class to convert tool UIDs into names accepted by model APIs and MCP clients.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public final class ToolNames {

    /** The maximum name length accepted by OpenAI and Gemini. */
    public static final int MAX_LENGTH = 64;

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{1," + MAX_LENGTH + "}");
    private static final Pattern INVALID_CHAR = Pattern.compile("[^A-Za-z0-9_-]");
    private static final int HASH_LENGTH = 8;

    private ToolNames() {
    }

    /**
     * Converts a tool UID into a name that only contains letters, digits, {@code _} and {@code -} and is at most
     * {@value #MAX_LENGTH} characters long. A valid UID is returned unchanged. Otherwise a short hash of the UID is
     * appended, so different UIDs do not map to the same name.
     *
     * @param uid the tool UID
     * @return the name for the model
     */
    public static String forModel(String uid) {
        if (VALID.matcher(uid).matches()) {
            return uid;
        }
        String base = INVALID_CHAR.matcher(uid).replaceAll("_");
        int maxBase = MAX_LENGTH - HASH_LENGTH - 1;
        if (base.length() > maxBase) {
            base = base.substring(0, maxBase);
        }
        return base + "_" + hash(uid);
    }

    private static String hash(String uid) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(uid.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, HASH_LENGTH);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
