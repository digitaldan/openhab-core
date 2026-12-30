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

import static org.openhab.core.auth.oauth2client.internal.Keyword.AUTHORIZATION_CODE;
import static org.openhab.core.auth.oauth2client.internal.Keyword.CLIENT_CREDENTIALS;
import static org.openhab.core.auth.oauth2client.internal.Keyword.CLIENT_ID;
import static org.openhab.core.auth.oauth2client.internal.Keyword.CLIENT_SECRET;
import static org.openhab.core.auth.oauth2client.internal.Keyword.CODE;
import static org.openhab.core.auth.oauth2client.internal.Keyword.CODE_VERIFIER;
import static org.openhab.core.auth.oauth2client.internal.Keyword.GRANT_TYPE;
import static org.openhab.core.auth.oauth2client.internal.Keyword.PASSWORD;
import static org.openhab.core.auth.oauth2client.internal.Keyword.REDIRECT_URI;
import static org.openhab.core.auth.oauth2client.internal.Keyword.REFRESH_TOKEN;
import static org.openhab.core.auth.oauth2client.internal.Keyword.SCOPE;
import static org.openhab.core.auth.oauth2client.internal.Keyword.USERNAME;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.FormRequestContent;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.StringRequestContent;
import org.eclipse.jetty.client.WWWAuthenticationProtocolHandler;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.http.HttpStatus;
import org.eclipse.jetty.util.Fields;
import org.openhab.core.auth.client.oauth2.AccessTokenResponse;
import org.openhab.core.auth.client.oauth2.AccessTokenResponseExtraFieldsAdapterFactory;
import org.openhab.core.auth.client.oauth2.OAuthException;
import org.openhab.core.auth.client.oauth2.OAuthHttpException;
import org.openhab.core.auth.client.oauth2.OAuthResponseException;
import org.openhab.core.io.net.http.HttpClientFactory;
import org.openhab.core.library.types.DateTimeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;

/**
 * Implementation of the OAuthConnector. It directly deals with the underlying http connections (using Jetty).
 * This is meant for internal use. OAuth2client's clients should look into {@code OAuthClientService} or
 * {@code OAuthFactory}
 *
 * @author Michael Bock - Initial contribution
 * @author Gary Tse - ESH adaptation
 */
@NonNullByDefault
public class OAuthConnector {

    private static final String HTTP_CLIENT_CONSUMER_NAME = "OAuthConnector";
    private static final int TIMEOUT_SECONDS = 10;
    private static final String FORM_CONTENT_TYPE = "application/x-www-form-urlencoded";
    private static final Pattern LINE_BREAK_OR_CONTROL = Pattern.compile("\\R|\\p{Cntrl}");
    private static final int MAX_LOGGED_LENGTH = 200;

    protected final HttpClientFactory httpClientFactory;

    private final @Nullable Fields extraFields;

    private final Logger logger = LoggerFactory.getLogger(OAuthConnector.class);

    protected final Gson gson;

    public OAuthConnector(HttpClientFactory httpClientFactory) {
        this(httpClientFactory, null, new GsonBuilder());
    }

    public OAuthConnector(HttpClientFactory httpClientFactory, @Nullable Fields extraFields) {
        this(httpClientFactory, extraFields, new GsonBuilder());
    }

    public OAuthConnector(HttpClientFactory httpClientFactory, GsonBuilder gsonBuilder) {
        this(httpClientFactory, null, gsonBuilder);
    }

    public OAuthConnector(HttpClientFactory httpClientFactory, @Nullable Fields extraFields, GsonBuilder gsonBuilder) {
        this.httpClientFactory = httpClientFactory;
        this.extraFields = extraFields;
        this.gson = getGson(gsonBuilder);
    }

    static Gson getGson(GsonBuilder gsonBuilder) {
        return gsonBuilder.setDateFormat(DateTimeType.DATE_PATTERN_JSON_COMPAT)
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .registerTypeAdapter(OAuthResponseException.class,
                        (JsonDeserializer<OAuthResponseException>) (json, typeOfT, context) -> {
                            OAuthResponseException result = new OAuthResponseException();
                            JsonObject jsonObject = json.getAsJsonObject();
                            JsonElement jsonElement;
                            jsonElement = jsonObject.get("error");
                            if (jsonElement != null && jsonElement.isJsonPrimitive()) {
                                result.setError(jsonElement.getAsString());
                            }
                            jsonElement = jsonObject.get("error_description");
                            if (jsonElement != null && jsonElement.isJsonPrimitive()) {
                                result.setErrorDescription(jsonElement.getAsString());
                            }
                            jsonElement = jsonObject.get("error_uri");
                            if (jsonElement != null && jsonElement.isJsonPrimitive()) {
                                result.setErrorUri(jsonElement.getAsString());
                            }
                            jsonElement = jsonObject.get("state");
                            if (jsonElement != null && jsonElement.isJsonPrimitive()) {
                                result.setState(jsonElement.getAsString());
                            }
                            return result;
                        })
                .registerTypeAdapter(Instant.class, (JsonDeserializer<Instant>) (json, typeOfT, context) -> {
                    try {
                        return Instant.parse(json.getAsString());
                    } catch (DateTimeParseException e) {
                        return LocalDateTime.parse(json.getAsString()).atZone(ZoneId.systemDefault()).toInstant();
                    }
                }).registerTypeAdapterFactory(new AccessTokenResponseExtraFieldsAdapterFactory()).create();
    }

    /**
     * Authorization Code Grant
     *
     * @param authorizationEndpoint The end point of the authorization provider that performs authorization of the
     *            resource owner
     * @param clientId Client identifier (will be URL-encoded)
     * @param redirectURI RFC 6749 section 3.1.2 (will be URL-encoded)
     * @param state Recommended to enhance security (will be URL-encoded)
     * @param scope Optional space separated list of scope (will be URL-encoded)
     *
     * @return A URL based on the authorizationEndpoint, with query parameters added.
     * @see <a href="https://tools.ietf.org/html/rfc6749#section-4.1.1">rfc6749 section-4.1.1</a>
     */
    public String getAuthorizationUrl(String authorizationEndpoint, String clientId, @Nullable String redirectURI,
            @Nullable String state, @Nullable String scope) {
        return getAuthorizationUrl(authorizationEndpoint, clientId, redirectURI, state, scope, Map.of());
    }

    /**
     * Authorization Code Grant, with further query parameters
     *
     * @param authorizationEndpoint The end point of the authorization provider that performs authorization of the
     *            resource owner
     * @param clientId Client identifier (will be URL-encoded)
     * @param redirectURI RFC 6749 section 3.1.2 (will be URL-encoded)
     * @param state Recommended to enhance security (will be URL-encoded)
     * @param scope Optional space separated list of scope (will be URL-encoded)
     * @param extraParameters Further query parameters, added in iteration order (will be URL-encoded)
     *
     * @return A URL based on the authorizationEndpoint, with query parameters added.
     */
    public String getAuthorizationUrl(String authorizationEndpoint, String clientId, @Nullable String redirectURI,
            @Nullable String state, @Nullable String scope, Map<String, String> extraParameters) {
        StringBuilder authorizationUrl = new StringBuilder(authorizationEndpoint);

        if (authorizationUrl.indexOf("?") == -1) {
            authorizationUrl.append('?');
        } else {
            authorizationUrl.append('&');
        }

        authorizationUrl.append("response_type=code");
        authorizationUrl.append("&client_id=").append(URLEncoder.encode(clientId, StandardCharsets.UTF_8));
        if (state != null) {
            authorizationUrl.append("&state=").append(URLEncoder.encode(state, StandardCharsets.UTF_8));
        }
        if (redirectURI != null) {
            authorizationUrl.append("&redirect_uri=").append(URLEncoder.encode(redirectURI, StandardCharsets.UTF_8));
        }
        if (scope != null) {
            authorizationUrl.append("&scope=").append(URLEncoder.encode(scope, StandardCharsets.UTF_8));
        }
        extraParameters.forEach(
                (name, value) -> authorizationUrl.append('&').append(URLEncoder.encode(name, StandardCharsets.UTF_8))
                        .append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8)));

        return authorizationUrl.toString();
    }

    /**
     * Resource Owner Password Credentials Grant
     *
     * @see <a href="https://tools.ietf.org/html/rfc6749#section-4.3">rfc6749 section-4.3</a>
     *
     * @param tokenUrl URL of the oauth provider that accepts access token requests.
     * @param username The resource owner username.
     * @param password The resource owner password.
     * @param clientId The client identifier issued to the client during the registration process
     * @param clientSecret The client secret. The client MAY omit the parameter if the client secret is an empty string.
     * @param scope Access Token Scope.
     * @param supportsBasicAuth Determines whether the oauth client should use HTTP Authorization header to the oauth
     *            provider.
     * @return Access Token
     * @throws IOException IO/ network exceptions
     * @throws OAuthException Other exceptions
     * @throws OAuthResponseException Error codes given by authorization provider, as in RFC 6749 section 5.2 Error
     *             Response
     */
    public AccessTokenResponse grantTypePassword(String tokenUrl, String username, String password,
            @Nullable String clientId, @Nullable String clientSecret, @Nullable String scope, boolean supportsBasicAuth)
            throws OAuthResponseException, OAuthException, IOException {
        HttpClient httpClient = null;
        try {
            httpClient = createHttpClient(tokenUrl);
            Request request = getMethod(httpClient, tokenUrl);
            Fields fields = initFields(GRANT_TYPE, PASSWORD, USERNAME, username, PASSWORD, password, SCOPE, scope);

            setAuthentication(clientId, clientSecret, request, fields, supportsBasicAuth);
            return doRequest(PASSWORD, httpClient, request, fields);
        } finally {
            shutdownQuietly(httpClient);
        }
    }

    /**
     * Refresh Token
     *
     * @see <a href="https://tools.ietf.org/html/rfc6749#section-6">rfc6749 section-6</a>
     *
     * @param tokenUrl URL of the oauth provider that accepts access token requests.
     * @param refreshToken The refresh token, which can be used to obtain new access tokens using authorization grant
     * @param clientId The client identifier issued to the client during the registration process
     * @param clientSecret The client secret. The client MAY omit the parameter if the client secret is an empty string.
     * @param scope Access Token Scope.
     * @param supportsBasicAuth Determines whether the oauth client should use HTTP Authorization header to the oauth
     *            provider.
     * @return Access Token
     * @throws IOException IO/ network exceptions
     * @throws OAuthException Other exceptions
     * @throws OAuthResponseException Error codes given by authorization provider, as in RFC 6749 section 5.2 Error
     *             Response
     */
    public AccessTokenResponse grantTypeRefreshToken(String tokenUrl, @Nullable String refreshToken,
            @Nullable String clientId, @Nullable String clientSecret, @Nullable String scope, boolean supportsBasicAuth)
            throws OAuthResponseException, OAuthException, IOException {
        HttpClient httpClient = null;
        try {
            httpClient = createHttpClient(tokenUrl);
            Request request = getMethod(httpClient, tokenUrl);
            Fields fields = initFields(GRANT_TYPE, REFRESH_TOKEN, REFRESH_TOKEN, refreshToken, SCOPE, scope);

            setAuthentication(clientId, clientSecret, request, fields, supportsBasicAuth);
            return doRequest(REFRESH_TOKEN, httpClient, request, fields);
        } finally {
            shutdownQuietly(httpClient);
        }
    }

    /**
     * Authorization Code Grant - part (E)
     *
     * @see <a href="https://tools.ietf.org/html/rfc6749#section-4.1.3">rfc6749 section-4.1.3</a>
     *
     * @param tokenUrl URL of the oauth provider that accepts access token requests.
     * @param authorizationCode to be used to trade with the oauth provider for access token
     * @param clientId The client identifier issued to the client during the registration process
     * @param clientSecret The client secret. The client MAY omit the parameter if the client secret is an empty string.
     * @param redirectUrl is the http request parameter which tells the oauth provider the URI to redirect the
     *            user-agent. This may/ may not be present as per agreement with the oauth provider.
     * @param supportsBasicAuth Determines whether the oauth client should use HTTP Authorization header to the oauth
     *            provider
     * @return Access Token
     * @throws IOException IO/ network exceptions
     * @throws OAuthException Other exceptions
     * @throws OAuthResponseException Error codes given by authorization provider, as in RFC 6749 section 5.2 Error
     *             Response
     */
    public AccessTokenResponse grantTypeAuthorizationCode(String tokenUrl, String authorizationCode, String clientId,
            @Nullable String clientSecret, @Nullable String redirectUrl, boolean supportsBasicAuth)
            throws OAuthResponseException, OAuthException, IOException {
        return grantTypeAuthorizationCode(tokenUrl, authorizationCode, clientId, clientSecret, redirectUrl,
                supportsBasicAuth, null);
    }

    /**
     * Authorization Code Grant - part (E), with the code verifier of PKCE
     *
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc7636#section-4.5">rfc7636 section-4.5</a>
     *
     * @param tokenUrl URL of the oauth provider that accepts access token requests.
     * @param authorizationCode to be used to trade with the oauth provider for access token
     * @param clientId The client identifier issued to the client during the registration process
     * @param clientSecret The client secret. The client MAY omit the parameter if the client secret is an empty string.
     * @param redirectUrl is the http request parameter which tells the oauth provider the URI to redirect the
     *            user-agent. This may/ may not be present as per agreement with the oauth provider.
     * @param supportsBasicAuth Determines whether the oauth client should use HTTP Authorization header to the oauth
     *            provider
     * @param codeVerifier The code verifier whose challenge was sent in the authorization request, or null if PKCE
     *            was not used
     * @return Access Token
     * @throws IOException IO/ network exceptions
     * @throws OAuthException Other exceptions
     * @throws OAuthResponseException Error codes given by authorization provider, as in RFC 6749 section 5.2 Error
     *             Response
     */
    public AccessTokenResponse grantTypeAuthorizationCode(String tokenUrl, String authorizationCode, String clientId,
            @Nullable String clientSecret, @Nullable String redirectUrl, boolean supportsBasicAuth,
            @Nullable String codeVerifier) throws OAuthResponseException, OAuthException, IOException {
        HttpClient httpClient = null;
        try {
            httpClient = createHttpClient(tokenUrl);
            Request request = getMethod(httpClient, tokenUrl);
            Fields fields = initFields(GRANT_TYPE, AUTHORIZATION_CODE, CODE, authorizationCode, REDIRECT_URI,
                    redirectUrl);
            // Put after the extra fields, so that none of them replaces it.
            if (codeVerifier != null) {
                fields.put(CODE_VERIFIER, codeVerifier);
            }

            setAuthentication(clientId, clientSecret, request, fields, supportsBasicAuth);
            return doRequest(AUTHORIZATION_CODE, httpClient, request, fields);
        } finally {
            shutdownQuietly(httpClient);
        }
    }

    /**
     * Client Credentials Grant
     *
     * @see <a href="https://tools.ietf.org/html/rfc6749#section-4.4">rfc6749 section-4.4</a>
     *
     * @param tokenUrl URL of the oauth provider that accepts access token requests.
     * @param clientId The client identifier issued to the client during the registration process
     * @param clientSecret The client secret. The client MAY omit the parameter if the client secret is an empty string.
     * @param scope Access Token Scope.
     * @param supportsBasicAuth Determines whether the oauth client should use HTTP Authorization header to the oauth
     *            provider
     * @return Access Token
     * @throws IOException IO/ network exceptions
     * @throws OAuthException Other exceptions
     * @throws OAuthResponseException Error codes given by authorization provider, as in RFC 6749 section 5.2 Error
     *             Response
     */
    public AccessTokenResponse grantTypeClientCredentials(String tokenUrl, String clientId,
            @Nullable String clientSecret, @Nullable String scope, boolean supportsBasicAuth)
            throws OAuthResponseException, OAuthException, IOException {
        HttpClient httpClient = null;
        try {
            httpClient = createHttpClient(tokenUrl);
            Request request = getMethod(httpClient, tokenUrl);
            Fields fields = initFields(GRANT_TYPE, CLIENT_CREDENTIALS, SCOPE, scope);

            setAuthentication(clientId, clientSecret, request, fields, supportsBasicAuth);
            return doRequest(CLIENT_CREDENTIALS, httpClient, request, fields);
        } finally {
            shutdownQuietly(httpClient);
        }
    }

    private Request getMethod(HttpClient httpClient, String tokenUrl) {
        // A redirect is not followed, so that the grant and the client secret only go to the token URL.
        Request request = httpClient.newRequest(tokenUrl).method(HttpMethod.POST).followRedirects(false)
                .timeout(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        request.headers(f -> {
            f.add(HttpHeader.ACCEPT, "application/json");
            f.add(HttpHeader.ACCEPT_CHARSET, StandardCharsets.UTF_8.name());
        });
        return request;
    }

    private void setAuthentication(@Nullable String clientId, @Nullable String clientSecret, Request request,
            Fields fields, boolean supportsBasicAuth) {
        logger.debug("Setting authentication for clientId {}. Using basic auth {}", clientId, supportsBasicAuth);
        if (supportsBasicAuth && clientSecret != null) {
            String authString = clientId + ":" + clientSecret;
            request.headers(f -> f.add(HttpHeader.AUTHORIZATION,
                    "Basic " + Base64.getEncoder().encodeToString(authString.getBytes(StandardCharsets.UTF_8))));
        } else {
            if (clientId != null) {
                fields.add(CLIENT_ID, clientId);
            }
            if (clientSecret != null) {
                fields.add(CLIENT_SECRET, clientSecret);
            }
        }
    }

    private Fields initFields(String... parameters) {
        Fields fields = new Fields();

        for (int i = 0; i < parameters.length; i += 2) {
            if (i + 1 < parameters.length && parameters[i] != null && parameters[i + 1] != null) {
                logger.debug("Oauth request parameter {}", parameters[i]);
                fields.add(parameters[i], parameters[i + 1]);
            }
        }

        Fields tmpExtraFields = extraFields;
        if (tmpExtraFields != null) {
            for (Fields.Field extra : tmpExtraFields) {
                logger.debug("Oauth request (extra) parameter {}", extra.getName());
                fields.put(extra);
            }
        }

        return fields;
    }

    /**
     * Makes a text of the server fit for the log: one line of limited length.
     */
    static String forLog(@Nullable String text) {
        // Gson sets a field to null if the answer says so.
        if (text == null) {
            return "";
        }
        String line = LINE_BREAK_OR_CONTROL.matcher(text).replaceAll(" ");
        return line.length() <= MAX_LOGGED_LENGTH ? line : line.substring(0, MAX_LOGGED_LENGTH) + "...";
    }

    private AccessTokenResponse doRequest(final String grantType, HttpClient httpClient, final Request request,
            Fields fields) throws OAuthResponseException, OAuthException, IOException {
        int statusCode = 0;
        String content = "";
        try {
            // Jetty 12's FormRequestContent appends ";charset=utf-8" to the content type, which Jetty 9 did not.
            // RFC 6749 (appendix B) defines the body as UTF-8 without a charset parameter, and strict token
            // endpoints may reject the parameter, so send the bare media type.
            final StringRequestContent entity = new StringRequestContent(FORM_CONTENT_TYPE,
                    FormRequestContent.convert(fields), StandardCharsets.UTF_8);
            Request requestWithContent = request.body(entity);
            final ContentResponse response = requestWithContent.send();

            statusCode = response.getStatus();
            content = response.getContentAsString();

            switch (statusCode) {
                case HttpStatus.OK_200 -> {
                    AccessTokenResponse jsonResponse = gson.fromJson(content, AccessTokenResponse.class);
                    if (jsonResponse == null) {
                        throw new OAuthHttpException("Empty response content when deserializing AccessTokenResponse",
                                statusCode);
                    }
                    jsonResponse.setCreatedOn(Instant.now()); // this is not supplied by the response
                    logger.debug("grant type {} to URL {} success", grantType, request.getURI());
                    return jsonResponse;
                }
                case HttpStatus.BAD_REQUEST_400 -> {
                    OAuthResponseException errorResponse = gson.fromJson(content, OAuthResponseException.class);
                    if (errorResponse == null) {
                        throw new OAuthHttpException("Empty response content when deserializing OAuthResponseException",
                                statusCode);
                    }
                    logger.error("grant type {} to URL {} failed with error code {}, description {}", grantType,
                            request.getURI(), forLog(errorResponse.getError()),
                            forLog(errorResponse.getErrorDescription()));

                    throw errorResponse;
                }
                case HttpStatus.UNAUTHORIZED_401 -> {
                    // Per RFC 6749 section 5.2, HTTP 401 indicates client authentication failure (invalid_client).
                    // The response body may contain JSON error details; fall back to invalid_client if not present
                    // or if the body is non-JSON (plain-text, HTML, etc.).
                    OAuthResponseException errorResponse = null;
                    if (!content.isBlank()) {
                        try {
                            errorResponse = gson.fromJson(content, OAuthResponseException.class);
                        } catch (JsonSyntaxException e) {
                            logger.debug(
                                    "grant type {} to URL {} returned HTTP 401 with non-JSON body, treating as invalid_client",
                                    grantType, request.getURI());
                        }
                    }
                    if (errorResponse == null || errorResponse.getError().isEmpty()) {
                        errorResponse = new OAuthResponseException();
                        errorResponse.setError("invalid_client");
                    }
                    logger.debug("grant type {} to URL {} failed with HTTP 401, error: {}, description: {}", grantType,
                            request.getURI(), forLog(errorResponse.getError()),
                            forLog(errorResponse.getErrorDescription()));
                    throw errorResponse;
                }
                default -> {
                    logger.error("grant type {} to URL {} failed with HTTP response code {}", grantType,
                            request.getURI(), statusCode);
                    throw new OAuthHttpException("Bad http response, http code " + statusCode, statusCode);
                }
            }
        } catch (InterruptedException | TimeoutException | ExecutionException e) {
            throw new IOException("Exception in oauth communication, grant type " + grantType, e);
        } catch (JsonSyntaxException e) {
            // The content is left out, because it may hold tokens.
            throw new OAuthHttpException(String.format(
                    "Unable to deserialize json into AccessTokenResponse/OAuthResponseException. httpCode: %d: %s",
                    statusCode, e.getMessage()), statusCode, e);
        }
    }

    /**
     * This is a special case where the httpClient (jetty) is created due to the need for certificate pinning.
     * If certificate pinning is needed, please refer to
     * {@code org.openhab.core.io.net.http.ExtensibleTrustManager ExtensibleTrustManager}.
     * The http client is created, used and then shutdown immediately after use. There is little reason to cache the
     * client/ connections
     * because oauth requests are short; and it may take hours/ days before the next request is needed.
     *
     * @param tokenUrl access token url
     * @return http client. This http client
     * @throws OAuthException If any exception is thrown while starting the http client.
     * @see org.openhab.core.io.net.http.ExtensibleTrustManager
     */
    protected HttpClient createHttpClient(String tokenUrl) throws OAuthException {
        HttpClient httpClient = httpClientFactory.createHttpClient(HTTP_CLIENT_CONSUMER_NAME);
        if (!httpClient.isStarted()) {
            try {
                httpClient.start();
            } catch (Exception e) {
                throw new OAuthException("Exception while starting httpClient, tokenUrl: " + tokenUrl, e);
            }
        }
        // Token endpoints may answer a refused grant with 401 and a JSON error but no WWW-Authenticate header (RFC 6749
        // section 5.2), which this handler would turn into a failure before the error can be read. It is added when
        // the client starts.
        httpClient.getProtocolHandlers().remove(WWWAuthenticationProtocolHandler.NAME);
        return httpClient;
    }

    protected void shutdownQuietly(@Nullable HttpClient httpClient) {
        try {
            if (httpClient != null) {
                httpClient.stop();
            }
        } catch (Exception e) {
            // there is nothing we can do here
            logger.error("Exception while shutting down httpClient, {}", e.getMessage(), e);
        }
    }
}
