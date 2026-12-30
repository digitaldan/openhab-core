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
package org.openhab.core.voice.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.openhab.core.audio.AudioManager;
import org.openhab.core.auth.Role;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.io.console.Console;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.storage.Storage;
import org.openhab.core.storage.StorageService;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.VoiceManager;
import org.openhab.core.voice.dialog.DialogRegistration;
import org.openhab.core.voice.internal.text.conversation.ConversationManagerImpl;
import org.openhab.core.voice.internal.text.conversation.PersistedConversationDTO;
import org.openhab.core.voice.internal.text.conversation.PersistedMessageDTO;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.openhab.core.voice.text.InterpretationArguments;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.openhab.core.voice.text.conversation.events.ConversationRemovedEvent;

/**
 * Tests for the conversation commands of {@link VoiceConsoleCommandExtension}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class VoiceConsoleCommandExtensionTest {
    private final StorageService storageServiceMock = mock(StorageService.class);
    private final EventPublisher eventPublisherMock = mock(EventPublisher.class);
    @SuppressWarnings("unchecked")
    private final Storage<PersistedConversationDTO> storageMock = mock(Storage.class);
    private final Console consoleMock = mock(Console.class);
    private final VoiceManager voiceManagerMock = mock(VoiceManager.class);
    private final ToolRegistry toolRegistryMock = mock(ToolRegistry.class);
    private final LocaleProvider localeProviderMock = mock(LocaleProvider.class);

    private @NonNullByDefault({}) VoiceConsoleCommandExtension extension;

    @BeforeEach
    public void setUp() {
        doReturn(storageMock).when(storageServiceMock).getStorage(eq(Conversation.class.getName()), any());
        ConversationManagerImpl conversationManager = new ConversationManagerImpl(storageServiceMock,
                eventPublisherMock, Map.of());
        when(localeProviderMock.getLocale()).thenReturn(Locale.ENGLISH);
        extension = new VoiceConsoleCommandExtension(conversationManager, voiceManagerMock, mock(AudioManager.class),
                localeProviderMock, mock(ItemRegistry.class), toolRegistryMock, mock(ItemPermissionResolver.class));
    }

    @Test
    public void oldToolsCommandListsTheTools() {
        Tool tool = mock(Tool.class);
        when(tool.getUID()).thenReturn("item-command");
        when(tool.getLabel(Locale.ENGLISH)).thenReturn("Send Command");
        when(toolRegistryMock.getAll()).thenReturn(List.of(tool));

        extension.execute(new String[] { "llmtools" }, consoleMock);

        verify(consoleMock).println("  Send Command (item-command)");
    }

    @Test
    public void oldToolsOptionSelectsToolsForInterpret() throws Exception {
        extension.execute(new String[] { "interpret", "--llm-tools", "a,b", "turn", "on" }, consoleMock);

        ArgumentCaptor<InterpretationArguments> captor = ArgumentCaptor.forClass(InterpretationArguments.class);
        verify(voiceManagerMock).interpret(eq("turn on"), captor.capture());
        assertEquals("a,b", captor.getValue().toolIdList());
    }

    @Test
    public void interpretRunsAsAdministrator() throws Exception {
        extension.execute(new String[] { "interpret", "turn", "on" }, consoleMock);

        ArgumentCaptor<InterpretationArguments> captor = ArgumentCaptor.forClass(InterpretationArguments.class);
        verify(voiceManagerMock).interpret(eq("turn on"), captor.capture());
        assertEquals(new ToolCaller(ToolSource.MODEL, null, Set.of(Role.ADMIN), "console"), captor.getValue().caller());
    }

    @Test
    public void oldToolsOptionSelectsToolsForRegisterDialog() {
        extension.execute(
                new String[] { "registerdialog", "--source", "mic", "--sink", "speaker", "--llm-tools", "a,b" },
                consoleMock);

        ArgumentCaptor<DialogRegistration> captor = ArgumentCaptor.forClass(DialogRegistration.class);
        verify(voiceManagerMock).registerDialog(captor.capture());
        assertEquals(List.of("a", "b"), captor.getValue().llmToolIds);
    }

    @ParameterizedTest
    @ValueSource(strings = { "kitchen.panel", "kitchen panel", "kitchen/panel" })
    public void conversationRemoveRemovesStoredConversationWithInvalidId(String id) {
        when(storageMock.get(id)).thenReturn(new PersistedConversationDTO(id, Instant.now(), Instant.now(),
                new ArrayList<>(List.of(new PersistedMessageDTO(1, ConversationRole.USER, "Hello")))));

        extension.execute(new String[] { "conversationremove", id }, consoleMock);

        verify(storageMock).remove(id);
        verify(storageMock, never()).put(anyString(), any());
        verify(eventPublisherMock).post(any(ConversationRemovedEvent.class));
        verifyNoInteractions(consoleMock);
    }
}
