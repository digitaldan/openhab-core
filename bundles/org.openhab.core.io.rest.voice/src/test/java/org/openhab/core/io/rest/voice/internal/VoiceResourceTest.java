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
package org.openhab.core.io.rest.voice.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.audio.AudioManager;
import org.openhab.core.audio.AudioSink;
import org.openhab.core.audio.AudioSource;
import org.openhab.core.auth.Authentication;
import org.openhab.core.auth.GenericUser;
import org.openhab.core.auth.Role;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.io.rest.LocaleService;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.VoiceManager;
import org.openhab.core.voice.dialog.DialogContext;
import org.openhab.core.voice.security.AudioSourceUsers;
import org.openhab.core.voice.stt.STTService;
import org.openhab.core.voice.text.HumanLanguageInterpreter;
import org.openhab.core.voice.text.InterpretationArguments;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationManager;
import org.openhab.core.voice.tts.TTSService;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

/**
 * Test class for {@link VoiceResource}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class VoiceResourceTest {

    private static final ToolCaller ANONYMOUS_USER = new ToolCaller(ToolSource.MODEL, null, Set.of(Role.USER), null);

    private LocaleService localeService = mock(LocaleService.class);
    private AudioManager audioManager = mock(AudioManager.class);
    private VoiceManager voiceManager = mock(VoiceManager.class);
    private ConversationManager conversationManager = mock(ConversationManager.class);
    private ToolRegistry toolRegistry = mock(ToolRegistry.class);
    private AudioSourceUsers audioSourceUsers = mock(AudioSourceUsers.class);
    private UserRegistry userRegistry = mock(UserRegistry.class);

    private VoiceResource voiceResource = new VoiceResource(localeService, audioManager, voiceManager,
            conversationManager, toolRegistry, audioSourceUsers, userRegistry);

    private SecurityContext anonymous = securityContext(null, Role.USER);

    @Test
    public void listsAudioSourcesWithoutTheirOwnLogin() {
        AudioSource mic = mock(AudioSource.class);
        when(mic.getId()).thenReturn("mic");
        when(mic.getLabel(any())).thenReturn("Microphone");
        AudioSource browser = mock(AudioSource.class);
        when(browser.getId()).thenReturn("browser");
        when(browser.getAuthentication()).thenReturn(new Authentication("alice", Role.USER));
        when(audioManager.getAllSources()).thenReturn(Set.of(mic, browser));
        when(audioSourceUsers.getAssignedUsers()).thenReturn(Map.of("mic", "kitchen", "unplugged", "admin"));
        when(userRegistry.getAll()).thenReturn(
                List.of(new GenericUser("kitchen", Set.of(Role.USER)), new GenericUser("admin", Set.of(Role.ADMIN))));

        AudioSourceUsersDTO dto = (AudioSourceUsersDTO) voiceResource.getAudioSourceUsers(null).getEntity();

        assertEquals(List.of("mic Microphone kitchen true", "unplugged unplugged admin false"), dto.sources.stream()
                .map(source -> source.id + " " + source.label + " " + source.user + " " + source.available).toList());
        assertEquals(List.of("admin true", "kitchen false"),
                dto.users.stream().map(user -> user.name + " " + user.admin).toList());
    }

    @Test
    public void refusesToAssignAnUnknownUser() {
        doThrow(new IllegalArgumentException("unknown")).when(audioSourceUsers).assignUser("mic", "nobody");

        assertEquals(400, voiceResource.setAudioSourceUser("mic", "nobody").getStatus());
        assertEquals(200, voiceResource.setAudioSourceUser("mic", "kitchen").getStatus());
    }

    @Test
    public void onlyAdministratorsManageAudioSourceUsers() {
        for (Method method : VoiceResource.class.getMethods()) {
            if (method.getName().contains("AudioSourceUser")) {
                assertArrayEquals(new String[] { Role.ADMIN },
                        Objects.requireNonNull(method.getAnnotation(RolesAllowed.class)).value());
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testListConversations() {
        Conversation conversation1 = mock(Conversation.class);
        when(conversation1.getId()).thenReturn("conv-1");
        when(conversation1.getCreated()).thenReturn(Instant.ofEpochMilli(1000));
        when(conversation1.getLastUpdated()).thenReturn(Instant.ofEpochMilli(2000));

        Conversation conversation2 = mock(Conversation.class);
        when(conversation2.getId()).thenReturn("conv-2");
        when(conversation2.getCreated()).thenReturn(Instant.ofEpochMilli(3000));
        when(conversation2.getLastUpdated()).thenReturn(Instant.ofEpochMilli(4000));

        when(conversationManager.getConversations()).thenReturn(List.of(conversation1, conversation2));

        Response response = voiceResource.listConversations();
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());

        List<ConversationInfoDTO> entity = (List<ConversationInfoDTO>) response.getEntity();
        assertNotNull(entity);
        assertEquals(2, entity.size());

        ConversationInfoDTO dto1 = entity.get(0);
        assertEquals("conv-1", dto1.id());
        assertEquals(Instant.ofEpochMilli(1000), dto1.created());
        assertEquals(Instant.ofEpochMilli(2000), dto1.lastUpdated());

        ConversationInfoDTO dto2 = entity.get(1);
        assertEquals("conv-2", dto2.id());
        assertEquals(Instant.ofEpochMilli(3000), dto2.created());
        assertEquals(Instant.ofEpochMilli(4000), dto2.lastUpdated());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testGetLLMTools() {
        Tool tool1 = mock(Tool.class);
        when(tool1.getUID()).thenReturn("tool-1");
        when(tool1.getLabel(any())).thenReturn("Tool 1");
        when(tool1.getDescription(any())).thenReturn("Description of tool 1");

        Tool tool2 = mock(Tool.class);
        when(tool2.getUID()).thenReturn("tool-2");
        when(tool2.getLabel(any())).thenReturn("Tool 2");
        when(tool2.getDescription(any())).thenReturn("Description of tool 2");

        when(toolRegistry.getTools(new ToolCaller(ToolSource.MODEL, null, Set.of(Role.USER), null), Set.of()))
                .thenReturn(List.of(tool1, tool2));

        Response response = voiceResource.getLLMTools(null, anonymous);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());

        List<LLMToolDTO> entity = (List<LLMToolDTO>) response.getEntity();
        assertNotNull(entity);
        assertEquals(2, entity.size());

        LLMToolDTO dto1 = entity.get(0);
        assertEquals("tool-1", dto1.id());
        assertEquals("Tool 1", dto1.label());
        assertEquals("Description of tool 1", dto1.description());

        LLMToolDTO dto2 = entity.get(1);
        assertEquals("tool-2", dto2.id());
        assertEquals("Tool 2", dto2.label());
        assertEquals("Description of tool 2", dto2.description());
    }

    @Test
    public void getLLMToolsOnlyListsToolsTheUserMayUse() {
        Tool tool = mock(Tool.class);
        when(tool.getUID()).thenReturn("admin-tool");
        when(toolRegistry.getAll()).thenReturn(List.of(tool));
        when(toolRegistry.getTools(any(), any())).thenReturn(List.of());

        Response response = voiceResource.getLLMTools(null, securityContext("bob", Role.USER));

        assertEquals(List.of(), response.getEntity());
        verify(toolRegistry).getTools(new ToolCaller(ToolSource.MODEL, "bob", Set.of(Role.USER), null), Set.of());
    }

    @Test
    public void testInterpretJsonNullOrBlankTextReturnsBadRequest() {
        Response nullResponse = voiceResource.interpret(null, null, anonymous);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), nullResponse.getStatus());

        InterpretationRequestDTO blankRequest = new InterpretationRequestDTO("   ", null, null, null, null);
        Response blankResponse = voiceResource.interpret(null, blankRequest, anonymous);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), blankResponse.getStatus());
    }

    @Test
    public void testInterpretJsonDefaultInterpreterAndTools() throws InterpretationException {
        HumanLanguageInterpreter hli = mock(HumanLanguageInterpreter.class);
        when(voiceManager.getDefaultHLIs()).thenReturn(List.of(hli));
        when(localeService.getLocale(null)).thenReturn(Locale.ENGLISH);
        when(voiceManager.interpret("Turn on the kitchen lights",
                new InterpretationArguments("", "", "*", null, Locale.ENGLISH, ANONYMOUS_USER))).thenReturn("Done");

        InterpretationRequestDTO request = new InterpretationRequestDTO("Turn on the kitchen lights", null, null, null,
                null);
        Response response = voiceResource.interpret(null, request, anonymous);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        assertEquals("Done", response.getEntity());

        request = new InterpretationRequestDTO("Turn on the kitchen lights", List.of(), null, null, null);
        response = voiceResource.interpret(null, request, anonymous);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        assertEquals("Done", response.getEntity());
    }

    @Test
    public void testInterpretJsonEmptyToolListOffersNoTools() throws InterpretationException {
        HumanLanguageInterpreter hli = mock(HumanLanguageInterpreter.class);
        when(voiceManager.getDefaultHLIs()).thenReturn(List.of(hli));
        when(localeService.getLocale(null)).thenReturn(Locale.ENGLISH);
        when(voiceManager.interpret("Hello",
                new InterpretationArguments("", "", "", null, Locale.ENGLISH, ANONYMOUS_USER))).thenReturn("Hi");

        InterpretationRequestDTO request = new InterpretationRequestDTO("Hello", null, null, List.of(), null);
        Response response = voiceResource.interpret(null, request, anonymous);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        assertEquals("Hi", response.getEntity());
    }

    @Test
    public void testInterpretJsonDefaultInterpreterNotFound() {
        when(voiceManager.getDefaultHLIs()).thenReturn(List.of());

        InterpretationRequestDTO request = new InterpretationRequestDTO("Turn on the kitchen lights", null, null, null,
                null);
        Response response = voiceResource.interpret(null, request, anonymous);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    }

    @Test
    public void testInterpretJsonWithAllParameters() throws InterpretationException {
        HumanLanguageInterpreter hli = mock(HumanLanguageInterpreter.class);
        when(voiceManager.getHLIsByIds(List.of("standard", "gemini"))).thenReturn(List.of(hli));
        when(localeService.getLocale("en")).thenReturn(Locale.ENGLISH);
        when(voiceManager.interpret("Turn on the kitchen lights", new InterpretationArguments("standard,gemini",
                "conv-1", "tool1,tool2", "Kitchen", Locale.ENGLISH, ANONYMOUS_USER))).thenReturn("Lights turned on");

        InterpretationRequestDTO request = new InterpretationRequestDTO("Turn on the kitchen lights",
                List.of("standard", "gemini"), "conv-1", List.of("tool1", "tool2"), "Kitchen");

        Response response = voiceResource.interpret("en", request, anonymous);
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        assertEquals("Lights turned on", response.getEntity());
    }

    @Test
    public void testInterpretTextInterpretationExceptionReturnsBadRequest() throws InterpretationException {
        HumanLanguageInterpreter hli = mock(HumanLanguageInterpreter.class);
        when(voiceManager.getHLIsByIds("hli1")).thenReturn(List.of(hli));
        when(voiceManager.getDefaultHLIs()).thenReturn(List.of(hli));
        when(localeService.getLocale(null)).thenReturn(Locale.ENGLISH);
        when(voiceManager.interpret(eq("Too long"), any(InterpretationArguments.class)))
                .thenThrow(new InterpretationException("Text exceeds the maximum length"));

        Response response = voiceResource.interpret(null, "conv-1", null, null, "Too long", "hli1", anonymous);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());

        response = voiceResource.interpret(null, "conv-1", null, null, "Too long", anonymous);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    }

    @Test
    public void testInterpretJsonSpecifiedInterpretersNotFound() {
        when(voiceManager.getHLIsByIds(List.of("unknown"))).thenReturn(List.of());

        InterpretationRequestDTO request = new InterpretationRequestDTO("Turn on the kitchen lights",
                List.of("unknown"), null, null, null);

        Response response = voiceResource.interpret(null, request, anonymous);
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    }

    @Test
    public void testInterpretJsonInterpretationExceptionReturnsBadRequest() throws InterpretationException {
        HumanLanguageInterpreter hli = mock(HumanLanguageInterpreter.class);
        when(voiceManager.getDefaultHLIs()).thenReturn(List.of(hli));
        when(localeService.getLocale(null)).thenReturn(Locale.ENGLISH);
        when(voiceManager.interpret(eq("Invalid"), any(InterpretationArguments.class)))
                .thenThrow(new InterpretationException("Cannot interpret"));

        InterpretationRequestDTO request = new InterpretationRequestDTO("Invalid", null, null, null, null);

        Response response = voiceResource.interpret(null, request, anonymous);
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "conv-1", "Conv_2", "ui-12-34" })
    public void testInterpretAcceptsValidConversationIds(String conversationId) throws InterpretationException {
        mockInterpreters();

        assertEquals(Response.Status.OK.getStatusCode(),
                voiceResource.interpret(null, conversationId, null, null, "hello", "system", anonymous).getStatus());
        assertEquals(Response.Status.OK.getStatusCode(),
                voiceResource.interpret(null, conversationId, null, null, "hello", anonymous).getStatus());
        assertEquals(Response.Status.OK.getStatusCode(), voiceResource
                .interpret(null, new InterpretationRequestDTO("hello", null, conversationId, null, null), anonymous)
                .getStatus());

        verify(voiceManager).interpret("hello",
                new InterpretationArguments("system", conversationId, "*", null, null, ANONYMOUS_USER));
        verify(voiceManager, times(2)).interpret("hello",
                new InterpretationArguments("", conversationId, "*", null, null, ANONYMOUS_USER));
    }

    @Test
    public void testInterpretReturnsBadRequestForInvalidConversationId() throws InterpretationException {
        mockInterpreters();
        String message = "Invalid conversation id 'kitchen.panel': must match "
                + ConversationManager.CONVERSATION_ID_REGEX;
        when(voiceManager.interpret(eq("hello"), any(InterpretationArguments.class)))
                .thenThrow(new InterpretationException(message));

        for (Response response : List.of(
                voiceResource.interpret(null, "kitchen.panel", null, null, "hello", "system", anonymous),
                voiceResource.interpret(null, "kitchen.panel", null, null, "hello", anonymous), voiceResource.interpret(
                        null, new InterpretationRequestDTO("hello", null, "kitchen.panel", null, null), anonymous))) {
            assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
            assertTrue(String.valueOf(response.getEntity()).contains(message));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "conv-1", "Conv_2", "_conv", "kitchen.panel", "kitchen panel", "k\u00f6che", "1conv",
            "-conv" })
    public void testConversationPathsAcceptExactlyTheValidConversationIds(String conversationId)
            throws NoSuchMethodException {
        boolean valid = Pattern.matches(ConversationManager.CONVERSATION_ID_REGEX, conversationId);
        for (var method : List.of(VoiceResource.class.getMethod("getConversation", String.class),
                VoiceResource.class.getMethod("deleteConversation", String.class, Integer.class))) {
            String path = Objects.requireNonNull(method.getAnnotation(Path.class)).value();
            String pathRegex = path.substring(path.indexOf("{id: ") + 5, path.lastIndexOf('}'));
            assertEquals(valid, Pattern.matches(pathRegex, conversationId), path);
        }
    }

    @Test
    public void testConversationPathsLimitConversationIdLength() throws NoSuchMethodException {
        for (var method : List.of(VoiceResource.class.getMethod("getConversation", String.class),
                VoiceResource.class.getMethod("deleteConversation", String.class, Integer.class))) {
            String path = Objects.requireNonNull(method.getAnnotation(Path.class)).value();
            String pathRegex = path.substring(path.indexOf("{id: ") + 5, path.lastIndexOf('}'));
            assertTrue(Pattern.matches(pathRegex, "a".repeat(128)), path);
            assertFalse(Pattern.matches(pathRegex, "a".repeat(129)), path);
        }
    }

    @Test
    public void testInterpretReturnsBadRequestForTooLongConversationId() throws InterpretationException {
        mockInterpreters();
        String conversationId = "a".repeat(129);
        String message = "Invalid conversation id: must not be longer than 128 characters";
        when(voiceManager.interpret(eq("hello"), any(InterpretationArguments.class)))
                .thenThrow(new InterpretationException(message));

        for (Response response : List.of(
                voiceResource.interpret(null, conversationId, null, null, "hello", "system", anonymous),
                voiceResource.interpret(null, conversationId, null, null, "hello", anonymous), voiceResource.interpret(
                        null, new InterpretationRequestDTO("hello", null, conversationId, null, null), anonymous))) {
            assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
            assertTrue(String.valueOf(response.getEntity()).contains(message));
        }
        verify(voiceManager).interpret("hello",
                new InterpretationArguments("system", conversationId, "*", null, null, ANONYMOUS_USER));
        verify(voiceManager, times(2)).interpret("hello",
                new InterpretationArguments("", conversationId, "*", null, null, ANONYMOUS_USER));
    }

    @Test
    public void testInterpretPassesAuthenticatedUserAndRoles() throws InterpretationException {
        mockInterpreters();
        SecurityContext admin = securityContext("alice", Role.ADMIN);
        ToolCaller caller = new ToolCaller(ToolSource.MODEL, "alice", Set.of(Role.ADMIN), null);

        voiceResource.interpret(null, "", null, null, "hello", "system", admin);
        voiceResource.interpret(null, "", null, null, "hello", admin);
        voiceResource.interpret(null, new InterpretationRequestDTO("hello", null, null, null, null), admin);

        verify(voiceManager).interpret("hello", new InterpretationArguments("system", "", "*", null, null, caller));
        verify(voiceManager, times(2)).interpret("hello", new InterpretationArguments("", "", "*", null, null, caller));
    }

    @Test
    public void onlyItsUserAndAdministratorsMakeAnAudioSourceListen() {
        AudioSource mic = mock(AudioSource.class);
        AudioSource shared = mock(AudioSource.class);
        when(audioManager.getSource("mic")).thenReturn(mic);
        when(audioManager.getSource("shared")).thenReturn(shared);
        when(audioSourceUsers.getCaller(mic))
                .thenReturn(new ToolCaller(ToolSource.MODEL, "alice", Set.of(Role.ADMIN), "mic"));
        when(audioSourceUsers.getCaller(shared)).thenReturn(ToolCaller.anonymous(ToolSource.MODEL, "shared"));
        // the microphone is the default audio source
        when(voiceManager.getDialogContextBuilder())
                .thenAnswer(invocation -> new DialogContext.Builder("openHAB", Locale.ENGLISH).withSource(mic)
                        .withSink(mock(AudioSink.class)).withSTT(mock(STTService.class)).withTTS(mock(TTSService.class))
                        .withHLIs(List.of(mock(HumanLanguageInterpreter.class))));

        for (SecurityContext other : List.of(securityContext("bob", Role.USER), anonymous)) {
            for (String sourceId : new String[] { "mic", null }) {
                assertEquals(403, startDialog(sourceId, other).getStatus());
                assertEquals(403, listenAndAnswer(sourceId, other).getStatus());
            }
        }
        verify(voiceManager, never()).startDialog(any());
        verify(voiceManager, never()).listenAndAnswer(any());

        SecurityContext[] allowed = { securityContext("alice", Role.USER), securityContext("admin", Role.ADMIN) };
        for (SecurityContext caller : allowed) {
            assertEquals(200, startDialog(null, caller).getStatus());
            assertEquals(200, listenAndAnswer("mic", caller).getStatus());
        }
        verify(voiceManager, times(allowed.length)).startDialog(argThat(context -> context.source() == mic));
        verify(voiceManager, times(allowed.length)).listenAndAnswer(argThat(context -> context.source() == mic));

        assertEquals(200, startDialog("shared", anonymous).getStatus());
        assertEquals(200, listenAndAnswer("shared", securityContext("bob", Role.USER)).getStatus());
        verify(voiceManager).startDialog(argThat(context -> context.source() == shared));
        verify(voiceManager).listenAndAnswer(argThat(context -> context.source() == shared));
    }

    private Response startDialog(@Nullable String sourceId, SecurityContext securityContext) {
        return voiceResource.startDialog(null, sourceId, null, null, null, null, null, null, null, null,
                securityContext);
    }

    private Response listenAndAnswer(@Nullable String sourceId, SecurityContext securityContext) {
        return voiceResource.listenAndAnswer(null, sourceId, null, null, null, null, null, null, securityContext);
    }

    private static SecurityContext securityContext(@Nullable String user, String role) {
        SecurityContext securityContext = mock(SecurityContext.class);
        if (user != null) {
            Principal principal = mock(Principal.class);
            when(principal.getName()).thenReturn(user);
            when(securityContext.getUserPrincipal()).thenReturn(principal);
        }
        when(securityContext.isUserInRole(role)).thenReturn(true);
        return securityContext;
    }

    private void mockInterpreters() throws InterpretationException {
        HumanLanguageInterpreter hli = mock(HumanLanguageInterpreter.class);
        when(voiceManager.getHLIsByIds("system")).thenReturn(List.of(hli));
        when(voiceManager.getDefaultHLIs()).thenReturn(List.of(hli));
        when(voiceManager.interpret(eq("hello"), any(InterpretationArguments.class))).thenReturn("hi");
    }
}
