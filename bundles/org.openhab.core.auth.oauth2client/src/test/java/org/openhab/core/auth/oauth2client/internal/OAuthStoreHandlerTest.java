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

import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.openhab.core.auth.client.oauth2.AccessTokenResponse;
import org.openhab.core.auth.client.oauth2.DeviceCodeResponseDTO;
import org.openhab.core.auth.client.oauth2.StorageCipher;
import org.openhab.core.storage.Storage;
import org.openhab.core.storage.StorageService;
import org.openhab.core.test.storage.VolatileStorage;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;

/**
 * The {@link OAuthStoreHandlerTest} contains tests for
 * {@link org.openhab.core.auth.oauth2client.internal.OAuthStoreHandlerImpl}
 *
 * @author Jacob Laursen - Initial contribution
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@NonNullByDefault
public class OAuthStoreHandlerTest {
    private @Mock @NonNullByDefault({}) StorageService storageService;
    private @Mock @NonNullByDefault({}) StorageCipher storageCipher;

    private static final String STORE_NAME = "StorageHandler.For.OAuthClientService";
    private static final String STORE_KEY_INDEX_OF_HANDLES = "INDEX_HANDLES";
    private static final String HANDLE = "my-handle";
    private static final String CIPHER_ID = "test-cipher";
    private @NonNullByDefault({}) Storage<String> storage;
    private @NonNullByDefault({}) OAuthStoreHandlerImpl storeHandler;

    private final Logger handlerLogger = (Logger) LoggerFactory.getLogger(OAuthStoreHandlerImpl.class);
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private @Nullable Level handlerLogLevel;

    @BeforeEach
    void initialize() throws IOException {
        storage = new VolatileStorage<>();
        Mockito.doReturn(storage).when(storageService).getStorage(STORE_NAME);
        storeHandler = new OAuthStoreHandlerImpl(storageService);

        handlerLogLevel = handlerLogger.getLevel();
        handlerLogger.setLevel(Level.TRACE);
        log.start();
        handlerLogger.addAppender(log);
    }

    @AfterEach
    void stopCapturingLog() {
        handlerLogger.detachAppender(log);
        handlerLogger.setLevel(handlerLogLevel);
    }

    @Test
    void loadAccessTokenResponseWhenCreatedOnIsLocalDateTime() throws GeneralSecurityException {
        final String handle = "test";
        final String createdOn = "2022-08-14T21:21:05.568991";
        final Instant expected = LocalDateTime.parse(createdOn).atZone(ZoneId.systemDefault()).toInstant();

        storage.put(StorageRecordType.ACCESS_TOKEN_RESPONSE.getKey(handle), getJsonforCreatedOn(createdOn));
        AccessTokenResponse response = storeHandler.loadAccessTokenResponse(handle);

        assertThat(response, is(notNullValue()));
        if (response != null) {
            assertThat(response.getCreatedOn(), is(expected));
        }
    }

    @Test
    void loadAccessTokenResponseWhenCreatedOnIsInstant() throws GeneralSecurityException {
        final String handle = "test";
        final String createdOn = "2022-08-14T19:21:05.568991Z";
        final Instant expected = Instant.parse(createdOn);

        storage.put(StorageRecordType.ACCESS_TOKEN_RESPONSE.getKey(handle), getJsonforCreatedOn(createdOn));
        AccessTokenResponse response = storeHandler.loadAccessTokenResponse(handle);

        assertThat(response, is(notNullValue()));
        if (response != null) {
            assertThat(response.getCreatedOn(), is(expected));
        }
    }

    @Test
    void savePersistedParamsShouldNotThrow() {
        final String handle = "test";

        storeHandler.savePersistedParams(handle, new PersistedParams());
    }

    @Test
    void loadAccessTokenResponseKeepsUnreadableRecordOutOfLog() throws GeneralSecurityException {
        storage.put(StorageRecordType.ACCESS_TOKEN_RESPONSE.getKey(HANDLE),
                "{\"accessToken\": \"secret-access\", \"refreshToken\": \"secret-refresh\"");

        assertThat(storeHandler.loadAccessTokenResponse(HANDLE), is(nullValue()));

        assertLogNamesHandleWithoutSecrets();
    }

    @Test
    void loadDeviceCodeResponseKeepsUnreadableRecordOutOfLog() throws GeneralSecurityException {
        storage.put(StorageRecordType.DEVICE_CODE_RESPONSE.getKey(HANDLE),
                "{\"deviceCode\": \"secret-device\", \"userCode\": \"secret-user\"");

        assertThat(storeHandler.loadDeviceCodeResponse(HANDLE), is(nullValue()));

        assertLogNamesHandleWithoutSecrets();
    }

    @Test
    void loadPersistedParamsKeepsUnreadableRecordOutOfLog() {
        storage.put(StorageRecordType.SERVICE_CONFIGURATION.getKey(HANDLE),
                "{\"clientId\": \"client\", \"clientSecret\": \"secret-client\"");

        assertThat(storeHandler.loadPersistedParams(HANDLE), is(nullValue()));

        assertLogNamesHandleWithoutSecrets();
    }

    @Test
    void deactivateKeepsUnreadableLastUsedRecordOutOfLog() {
        storage.put(STORE_KEY_INDEX_OF_HANDLES, HANDLE);
        storage.put(StorageRecordType.LAST_USED.getKey(HANDLE), "{\"value\": \"secret-value\"");

        storeHandler.deactivate();

        assertLogNamesHandleWithoutSecrets();
    }

    @Test
    void loadAccessTokenResponseLogsHandleInsteadOfTokensWhenDecrypting() throws GeneralSecurityException {
        useCipherTurningStoredIntoSecret();
        storage.put(StorageRecordType.ACCESS_TOKEN_RESPONSE.getKey(HANDLE),
                "{\"accessToken\": \"stored-access\", \"tokenType\": \"Bearer\", \"expiresIn\": 60, \"refreshToken\": \"stored-refresh\"}");

        AccessTokenResponse response = storeHandler.loadAccessTokenResponse(HANDLE);

        assertThat(response, is(notNullValue()));
        if (response != null) {
            assertThat(response.getAccessToken(), is("secret-access"));
            assertThat(response.getRefreshToken(), is("secret-refresh"));
        }
        assertLogNamesHandleWithoutSecrets();
    }

    @Test
    void loadDeviceCodeResponseLogsHandleInsteadOfCodesWhenDecrypting() throws GeneralSecurityException {
        useCipherTurningStoredIntoSecret();
        storage.put(StorageRecordType.DEVICE_CODE_RESPONSE.getKey(HANDLE),
                "{\"deviceCode\": \"stored-device\", \"userCode\": \"stored-user\", \"verificationUri\": \"stored-uri\", \"verificationUriComplete\": \"stored-complete\", \"expiresIn\": 60, \"interval\": 5}");

        DeviceCodeResponseDTO response = storeHandler.loadDeviceCodeResponse(HANDLE);

        assertThat(response, is(notNullValue()));
        if (response != null) {
            assertThat(response.getDeviceCode(), is("secret-device"));
            assertThat(response.getUserCode(), is("secret-user"));
        }
        assertLogNamesHandleWithoutSecrets();
    }

    /**
     * Makes the handler use a cipher that reads a stored "stored-x" as "secret-x".
     */
    private void useCipherTurningStoredIntoSecret() throws GeneralSecurityException {
        when(storageCipher.getUniqueCipherId()).thenReturn(CIPHER_ID);
        when(storageCipher.decrypt(anyString()))
                .thenAnswer(invocation -> invocation.<String> getArgument(0).replace("stored-", "secret-"));
        storeHandler.setStorageCipher(storageCipher);
        storeHandler.activate(Map.of("CIPHER_TARGET", CIPHER_ID));
    }

    private void assertLogNamesHandleWithoutSecrets() {
        List<String> texts = log.list.stream().map(event -> {
            StringBuilder text = new StringBuilder(event.getFormattedMessage());
            for (IThrowableProxy cause = event.getThrowableProxy(); cause != null; cause = cause.getCause()) {
                text.append(' ').append(cause.getMessage());
            }
            return text.toString();
        }).toList();

        assertThat(texts, everyItem(not(containsString("secret-"))));
        assertThat(texts, everyItem(not(containsString("stored-"))));
        assertThat(texts, hasItem(containsString(HANDLE)));
    }

    private String getJsonforCreatedOn(String createdOn) {
        return "{\"accessToken\": \"x\", \"tokenType\": \"Bearer\", \"expiresIn\": 2592000, \"refreshToken\": \"x\", \"createdOn\": \""
                + createdOn + "\"}";
    }
}
