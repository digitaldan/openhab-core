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
package org.openhab.core.voice.internal.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.auth.Role;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.internal.VoiceConfigurationConstants;
import org.openhab.core.voice.text.HumanLanguageInterpreter;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationRole;

/**
 * Unit tests for {@link InterpretationService}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class InterpretationServiceTest {

    private static final ToolCaller CALLER = ToolCaller.anonymous(ToolSource.MODEL, null);

    private @NonNullByDefault({}) InterpretationService service;
    private @NonNullByDefault({}) SystemPromptEnricher systemPromptEnricher;
    private final ToolRegistry toolRegistry = mock(ToolRegistry.class);
    private final ToolPermissions toolPermissions = mock(ToolPermissions.class);

    private @NonNullByDefault({}) Conversation conversation;
    private @NonNullByDefault({}) HumanLanguageInterpreter hli1;
    private @NonNullByDefault({}) HumanLanguageInterpreter hli2;

    @BeforeEach
    public void setUp() {
        LocaleProvider localeProvider = mock(LocaleProvider.class);
        when(localeProvider.getLocale()).thenReturn(Locale.ENGLISH);

        systemPromptEnricher = mock(SystemPromptEnricher.class);
        when(toolPermissions.hasAccess(any())).thenReturn(true);
        when(systemPromptEnricher.enrich(any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service = new InterpretationService(localeProvider, systemPromptEnricher, toolRegistry, toolPermissions,
                Map.of());

        conversation = mock(Conversation.class);
        hli1 = mock(HumanLanguageInterpreter.class);
        hli2 = mock(HumanLanguageInterpreter.class);
        when(hli1.getId()).thenReturn("hli1");
        when(hli2.getId()).thenReturn("hli2");
    }

    @Test
    public void refusesCallersWithoutAccess() throws Exception {
        when(toolPermissions.hasAccess(CALLER)).thenReturn(false);

        assertThrows(InterpretationException.class, () -> service.interpret("turn on light", List.of(hli1),
                conversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));

        verifyNoInteractions(conversation);
        verify(hli1, never()).interpret(any(Locale.class), any(InterpreterContext.class));
    }

    @Test
    public void interpretSuccessOnFirstInterpreter() throws Exception {
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        InterpreterReply result = service.interpret("turn on light", List.of(hli1, hli2), conversation, List.of(),
                Locale.ENGLISH, null, "base", CALLER, true);

        assertEquals(InterpreterReply.answer("success answer"), result);
        verify(conversation).addMessage(ConversationRole.USER, "turn on light");
        verify(hli1).interpret(eq(Locale.ENGLISH), any(InterpreterContext.class));
        verify(hli2, never()).interpret(any(Locale.class), any(InterpreterContext.class));
    }

    @Test
    public void interpretFallsBackOnExceptionToNextInterpreter() throws Exception {
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenThrow(new InterpretationException("hli1 failed"));
        when(hli2.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("hli2 answer"));

        InterpreterReply result = service.interpret("turn on light", List.of(hli1, hli2), conversation, List.of(),
                Locale.ENGLISH, null, "base", CALLER, true);

        assertEquals(InterpreterReply.answer("hli2 answer"), result);
        verify(hli1).interpret(eq(Locale.ENGLISH), any(InterpreterContext.class));
        verify(hli2).interpret(eq(Locale.ENGLISH), any(InterpreterContext.class));
    }

    @Test
    public void interpretRemovesMessagesOfFailedInterpreterBeforeTryingTheNext() throws Exception {
        Conversation realConversation = new Conversation("conv");
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class))).thenAnswer(invocation -> {
            InterpreterContext context = invocation.getArgument(1);
            context.conversation().addMessage(ConversationRole.THINKING, "I should turn on the light.");
            context.conversation().addMessage(ConversationRole.TOOL_CALL, "{\"tool\":\"t\",\"params\":{}}");
            context.conversation().addMessage(ConversationRole.TOOL_RETURN, "Missing required input 'item'.");
            throw new InterpretationException("hli1 failed");
        });
        when(hli2.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class))).thenAnswer(invocation -> {
            InterpreterContext context = invocation.getArgument(1);
            Conversation.Message last = Objects.requireNonNull(context.conversation().getLastMessage());
            assertEquals(ConversationRole.USER, last.role());
            return InterpreterReply.answer("hli2 answer");
        });

        assertEquals(InterpreterReply.answer("hli2 answer"), service.interpret("turn on light", List.of(hli1, hli2),
                realConversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));
        assertEquals(1, realConversation.getMessages().size());
    }

    @Test
    public void interpretKeepsMessagesOfUnrecoverableInterpreter() throws Exception {
        Conversation realConversation = new Conversation("conv");
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class))).thenAnswer(invocation -> {
            InterpreterContext context = invocation.getArgument(1);
            context.conversation().addMessage(ConversationRole.TOOL_CALL, "{\"tool\":\"t\",\"params\":{}}");
            context.conversation().addMessage(ConversationRole.TOOL_RETURN, "done");
            throw new UnrecoverableInterpretationException("The model is not reachable.");
        });

        assertThrows(UnrecoverableInterpretationException.class, () -> service.interpret("turn on light",
                List.of(hli1, hli2), realConversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));

        verify(hli2, never()).interpret(any(Locale.class), any(InterpreterContext.class));
        assertEquals(
                List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN,
                        ConversationRole.OPENHAB),
                realConversation.getMessages().stream().map(Conversation.Message::role).toList());
    }

    @Test
    public void interpretPassesCallerToInterpreter() throws Exception {
        ToolCaller admin = new ToolCaller(ToolSource.MODEL, "alice", Set.of(Role.ADMIN), null);
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        service.interpret("turn on light", List.of(hli1), conversation, List.of(), Locale.ENGLISH, null, "base", admin,
                true);

        verify(hli1).interpret(eq(Locale.ENGLISH), argThat((InterpreterContext ctx) -> admin.equals(ctx.caller())));
    }

    @Test
    public void interpretUnrecoverableExceptionAbortsImmediatelyAndRecordsError() throws Exception {
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenThrow(new UnrecoverableInterpretationException("fatal error"));

        assertThrows(UnrecoverableInterpretationException.class, () -> service.interpret("turn on light",
                List.of(hli1, hli2), conversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));

        verify(hli2, never()).interpret(any(Locale.class), any(InterpreterContext.class));
        verify(conversation).addMessage(ConversationRole.OPENHAB, "fatal error");
    }

    @Test
    public void interpretAllFailRecordsExceptionAndThrows() throws Exception {
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenThrow(new InterpretationException("error1"));
        when(hli2.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenThrow(new InterpretationException("error2"));

        assertThrows(InterpretationException.class, () -> service.interpret("turn on light", List.of(hli1, hli2),
                conversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));

        verify(conversation).addMessage(ConversationRole.OPENHAB, "error2");
    }

    @Test
    public void interpretOffersAllToolsTheCallerMayUseForTheWildcard() throws Exception {
        Tool light = tool("light");
        Tool radio = tool("radio");
        when(toolRegistry.getTools(CALLER, Set.of())).thenReturn(List.of(light, radio));
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        service.interpret("turn on light", List.of(hli1), conversation, List.of("*"), Locale.ENGLISH, null, "base",
                CALLER, true);

        verify(hli1).interpret(eq(Locale.ENGLISH),
                argThat((InterpreterContext ctx) -> List.of(light, radio).equals(ctx.tools())));
    }

    @Test
    public void interpretOffersNoToolsForAnEmptySelection() throws Exception {
        Tool light = tool("light");
        when(toolRegistry.getTools(CALLER, Set.of())).thenReturn(List.of(light));
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        service.interpret("turn on light", List.of(hli1), conversation, List.of(), Locale.ENGLISH, null, "base", CALLER,
                true);

        verify(hli1).interpret(eq(Locale.ENGLISH), argThat((InterpreterContext ctx) -> ctx.tools().isEmpty()));
    }

    @Test
    public void interpretOffersTheSelectedToolsTheCallerMayUse() throws Exception {
        Tool light = tool("light");
        Tool radio = tool("radio");
        when(toolRegistry.getTools(CALLER, Set.of())).thenReturn(List.of(light, radio));
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        service.interpret("turn on light", List.of(hli1), conversation, List.of("radio", "admin-tool"), Locale.ENGLISH,
                null, "base", CALLER, true);

        verify(hli1).interpret(eq(Locale.ENGLISH),
                argThat((InterpreterContext ctx) -> List.of(radio).equals(ctx.tools())));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void interpretTellsInterpretersWhetherTheUserCanReply(boolean canReply) throws Exception {
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        service.interpret("unlock the door", List.of(hli1), conversation, List.of(), Locale.ENGLISH, null, "base",
                CALLER, canReply);

        verify(hli1).interpret(eq(Locale.ENGLISH), argThat((InterpreterContext ctx) -> ctx.canReply() == canReply));
    }

    @Test
    public void interpretEnrichesSystemPromptAndPassesToContext() throws Exception {
        when(systemPromptEnricher.enrich(eq("base prompt"), any(), eq(Locale.ENGLISH), any(), any()))
                .thenReturn("enriched prompt");
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        service.interpret("turn on light", List.of(hli1), conversation, List.of(), Locale.ENGLISH, null, "base prompt",
                CALLER, true);

        verify(systemPromptEnricher).enrich(eq("base prompt"), eq(List.of()), eq(Locale.ENGLISH), any(), any());
        verify(hli1).interpret(eq(Locale.ENGLISH),
                argThat((InterpreterContext ctx) -> "enriched prompt".equals(ctx.systemPrompt())));
    }

    @Test
    public void interpretRejectsTooLongTextWithoutAddingMessageOrCallingInterpreter() throws Exception {
        String text = "a".repeat(VoiceConfigurationConstants.DEFAULT_MAX_USER_TEXT_LENGTH + 1);

        assertThrows(InterpretationException.class, () -> service.interpret(text, List.of(hli1, hli2), conversation,
                List.of(), Locale.ENGLISH, null, "base", CALLER, true));

        verify(conversation, never()).addMessage(any(), any());
        verify(hli1, never()).interpret(any(Locale.class), any(InterpreterContext.class));
        verify(hli2, never()).interpret(any(Locale.class), any(InterpreterContext.class));
    }

    @Test
    public void interpretAcceptsTextOfMaximumLength() throws Exception {
        String text = "a".repeat(VoiceConfigurationConstants.DEFAULT_MAX_USER_TEXT_LENGTH);
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));

        assertEquals(InterpreterReply.answer("success answer"), service.interpret(text, List.of(hli1), conversation,
                List.of(), Locale.ENGLISH, null, "base", CALLER, true));
        verify(conversation).addMessage(ConversationRole.USER, text);
    }

    @Test
    public void maxTextLengthIsTakenFromConfigurationAndUpdated() throws Exception {
        when(hli1.interpret(eq(Locale.ENGLISH), any(InterpreterContext.class)))
                .thenReturn(InterpreterReply.answer("success answer"));
        LocaleProvider localeProvider = mock(LocaleProvider.class);
        service = new InterpretationService(localeProvider, systemPromptEnricher, toolRegistry, toolPermissions,
                Map.of(VoiceConfigurationConstants.CONFIG_MAX_USER_TEXT_LENGTH, "2000"));

        service.checkTextLength("a".repeat(2000));
        assertThrows(InterpretationException.class, () -> service.interpret("a".repeat(2001), List.of(hli1),
                conversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));

        service.modified(Map.of(VoiceConfigurationConstants.CONFIG_MAX_USER_TEXT_LENGTH, 3000));
        assertEquals(InterpreterReply.answer("success answer"), service.interpret("a".repeat(3000), List.of(hli1),
                conversation, List.of(), Locale.ENGLISH, null, "base", CALLER, true));
        assertThrows(InterpretationException.class, () -> service.checkTextLength("a".repeat(3001)));
    }

    @Test
    public void maxTextLengthBelowMinimumIsRaisedToMinimum() throws Exception {
        service.modified(Map.of(VoiceConfigurationConstants.CONFIG_MAX_USER_TEXT_LENGTH, 0));

        service.checkTextLength("a".repeat(VoiceConfigurationConstants.MIN_MAX_USER_TEXT_LENGTH));
        assertThrows(InterpretationException.class,
                () -> service.checkTextLength("a".repeat(VoiceConfigurationConstants.MIN_MAX_USER_TEXT_LENGTH + 1)));
    }

    private static Tool tool(String uid) {
        Tool tool = mock(Tool.class);
        when(tool.getUID()).thenReturn(uid);
        return tool;
    }
}
