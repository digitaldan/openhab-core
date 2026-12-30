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
package org.openhab.core.voice.internal.text.interpreter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.openhab.core.auth.Role;
import org.openhab.core.items.GroupItem;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.Metadata;
import org.openhab.core.items.MetadataKey;
import org.openhab.core.items.MetadataRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolExecutor.Outcome;
import org.openhab.core.tool.ToolExecutor.Outcome.Status;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.openhab.core.voice.text.conversation.ToolCall;

/**
 * Tests for {@link SentenceInterpreter}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class SentenceInterpreterTest {

    private static final String STATION_SENTENCE = "play {station} [in the {location}]";
    private static final ToolInput STATION = new ToolInput("station", ToolInputType.STRING, "the station", true);
    private static final ToolInput DOOR = new ToolInput("door", ToolInputType.STRING, "the door", true);
    private static final ToolCaller CALLER = ToolCaller.anonymous(ToolSource.MODEL, "kitchen-mic");
    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");

    private @Mock @NonNullByDefault({}) ToolRegistry toolRegistry;
    private @Mock @NonNullByDefault({}) ToolExecutor toolExecutor;
    private @Mock @NonNullByDefault({}) ItemRegistry itemRegistry;
    private @Mock @NonNullByDefault({}) MetadataRegistry metadataRegistry;
    private @Mock @NonNullByDefault({}) ItemPermissionResolver itemPermissionResolver;
    private @Mock @NonNullByDefault({}) Clock clock;

    private final List<Tool> tools = new ArrayList<>();
    private @NonNullByDefault({}) ToolConfirmations confirmations;
    private @NonNullByDefault({}) SentenceInterpreter interpreter;

    @BeforeEach
    public void setUp() {
        when(itemRegistry.getAll()).thenReturn(List.of(location("Kitchen", "Kitchen"), location("Office", "Office"),
                location("FamilyRoom", "Family Room")));
        MetadataKey synonyms = new MetadataKey("synonyms", "FamilyRoom");
        when(metadataRegistry.get(synonyms)).thenReturn(new Metadata(synonyms, "den,lounge", null));
        when(itemPermissionResolver.isAccessible(any(), any())).thenReturn(true);
        when(toolRegistry.getTools(any(), any())).thenReturn(tools);
        when(toolExecutor.call(any(), any(), any(), anyBoolean())).thenReturn(new Outcome(Status.DONE, ""));
        when(clock.instant()).thenReturn(NOW);

        confirmations = new ToolConfirmations(clock);
        interpreter = new SentenceInterpreter(toolRegistry, toolExecutor, confirmations, itemRegistry, metadataRegistry,
                itemPermissionResolver);
    }

    @Test
    public void callsTheToolWithPlaceholdersAndTheSpokenLocation() throws Exception {
        addTool("radio", List.of(STATION), STATION_SENTENCE);
        outcome("radio", Status.DONE, "Playing Top Hits");

        assertEquals("Playing Top Hits", interpreter.interpret(Locale.ENGLISH, "Play Top Hits in the kitchen."));

        ToolContext context = calledContext("radio");
        assertEquals(Map.of("station", "Top Hits"), calledInputs("radio"));
        assertEquals(ToolSource.SENTENCE, context.caller().source());
        assertEquals(Locale.ENGLISH, context.locale());
        assertEquals("Kitchen", context.locationItem());
        assertEquals("Play Top Hits in the kitchen.", context.text());
    }

    @Test
    public void fillsALocationInput() throws Exception {
        addTool("heat", List.of(new ToolInput("location", ToolInputType.STRING, "the room", true)),
                "warm up the {location}");

        interpreter.interpret(Locale.ENGLISH, "warm up the den");

        assertEquals(Map.of("location", "FamilyRoom"), calledInputs("heat"));
        assertEquals("FamilyRoom", calledContext("heat").locationItem());
    }

    @Test
    public void usesTheSpeakersLocationWhenNoneIsSaid() throws Exception {
        addTool("radio", List.of(STATION), STATION_SENTENCE);
        Conversation conversation = new Conversation("chat");
        conversation.addMessage(ConversationRole.USER, "play Top Hits");
        ToolCaller dialogCaller = new ToolCaller(ToolSource.MODEL, "dan", Set.of(Role.ADMIN), "dialog");

        InterpreterReply reply = interpreter.interpret(Locale.ENGLISH,
                new InterpreterContext(conversation, tools, "Office", null, dialogCaller, true));

        assertEquals(InterpreterReply.answer("Ok."), reply);
        ToolContext context = calledContext("radio");
        assertEquals("Office", context.locationItem());
        assertEquals("chat", context.conversationId());
        assertEquals(new ToolCaller(ToolSource.SENTENCE, "dan", Set.of(Role.ADMIN), "dialog"), context.caller());
        verify(toolRegistry).getTools(context.caller(), Set.of());
        List<Conversation.Message> messages = conversation.getMessages();
        assertEquals(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN,
                ConversationRole.OPENHAB), messages.stream().map(Conversation.Message::role).toList());
        assertEquals(new ToolCall("radio", Map.of("station", "Top Hits")),
                ToolCall.fromJson(messages.get(1).content()));
        assertEquals("Ok.", messages.get(3).content());
    }

    @Test
    public void onlyUsesTheSelectedTools() throws Exception {
        addTool("radio", List.of(STATION), "play {station}");
        addTool("news", List.of(), "play the news");
        List<Tool> selected = List.of(tools.get(1));

        assertThrows(InterpretationException.class,
                () -> interpreter.interpret(Locale.ENGLISH, context("play Top Hits", selected)));
        interpreter.interpret(Locale.ENGLISH, context("play the news", selected));

        verify(toolExecutor, never()).call(eq("radio"), any(), any(), anyBoolean());
        verify(toolExecutor).call(eq("news"), any(), any(), eq(false));
    }

    @Test
    public void passesNoConversationIdForAnUnsavedConversation() throws Exception {
        addTool("news", List.of(), "play the news");
        Conversation conversation = new Conversation("");
        conversation.addMessage(ConversationRole.USER, "play the news");

        interpreter.interpret(Locale.ENGLISH, new InterpreterContext(conversation, tools, null, null));

        assertNull(calledContext("news").conversationId());
    }

    @Test
    public void skipsSentencesWithAPlaceholderWithoutInput() {
        addTool("radio", List.of(), "play {station}");

        assertThrows(InterpretationException.class, () -> interpreter.interpret(Locale.ENGLISH, "play Top Hits"));

        verifyNoInteractions(toolExecutor);
    }

    @Test
    public void triesSentencesWithMoreWordsFirst() throws Exception {
        addTool("radio", List.of(STATION), "play {station}");
        addTool("news", List.of(), "play the news");

        interpreter.interpret(Locale.ENGLISH, "play the news");

        verify(toolExecutor).call(eq("news"), any(), any(), eq(false));
        verify(toolExecutor, never()).call(eq("radio"), any(), any(), anyBoolean());
    }

    @Test
    public void triesTheNextSentenceWhenDeclined() throws Exception {
        addTool("radio", List.of(STATION), STATION_SENTENCE);
        outcome("radio", Status.DECLINED, "Not a station");
        addTool("anything", List.of(new ToolInput("thing", ToolInputType.STRING, "", true)), "play {thing}");
        outcome("anything", Status.DONE, "Playing it");

        assertEquals("Playing it", interpreter.interpret(Locale.ENGLISH, "play the kitchen speaker"));

        verify(toolExecutor).call(eq("radio"), any(), any(), eq(false));
        assertEquals(Map.of("thing", "the kitchen speaker"), calledInputs("anything"));
    }

    @Test
    public void triesAToolOnlyOnceAfterItDeclines() {
        addTool("radio", List.of(STATION), "play the {station}", "play {station}");
        outcome("radio", Status.DECLINED, "Not a station");

        assertThrows(InterpretationException.class, () -> interpreter.interpret(Locale.ENGLISH, "play the jazz"));

        verify(toolExecutor, times(1)).call(eq("radio"), any(), any(), anyBoolean());
    }

    @Test
    public void passesTheRequestOnWhenNothingMatches() {
        addTool("radio", List.of(STATION), STATION_SENTENCE);

        InterpretationException e = assertThrows(InterpretationException.class,
                () -> interpreter.interpret(Locale.ENGLISH, "what's the weather"));

        assertFalse(e instanceof UnrecoverableInterpretationException);
        assertEquals("Sorry, I didn't get that.", e.getMessage());
        verifyNoInteractions(toolExecutor);
    }

    @Test
    public void passesTheRequestOnWhenAllToolsDecline() {
        addTool("radio", List.of(STATION), STATION_SENTENCE);
        outcome("radio", Status.DECLINED, "Not a station");

        InterpretationException e = assertThrows(InterpretationException.class,
                () -> interpreter.interpret(Locale.ENGLISH, "play Panic in the Streets"));

        assertFalse(e instanceof UnrecoverableInterpretationException);
    }

    @Test
    public void asksToConfirmAndCallsTheToolOnYes() throws Exception {
        addUnlock();
        addTool("anything", List.of(new ToolInput("thing", ToolInputType.STRING, "", true)), "unlock {thing}");
        Conversation conversation = new Conversation("chat");

        assertEquals(InterpreterReply.question("Should I run Unlock (door: front)?"),
                ask(conversation, "unlock the front door", CALLER, true));
        verify(toolExecutor, never()).call(eq("unlock"), any(), any(), eq(true));

        assertEquals("The door is unlocked.", say(conversation, "Yes!", CALLER, true));
        ArgumentCaptor<ToolContext> context = ArgumentCaptor.forClass(ToolContext.class);
        verify(toolExecutor).call(eq("unlock"), eq(Map.of("door", "front")), context.capture(), eq(true));
        assertEquals(ToolCaller.anonymous(ToolSource.SENTENCE, "kitchen-mic"), context.getValue().caller());
        assertEquals("unlock the front door", context.getValue().text());
        verify(toolExecutor, never()).call(eq("anything"), any(), any(), anyBoolean());
        assertEquals(
                List.of(ConversationRole.USER, ConversationRole.OPENHAB, ConversationRole.USER,
                        ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN, ConversationRole.OPENHAB),
                conversation.getMessages().stream().map(Conversation.Message::role).toList());
    }

    @Test
    public void anotherReplyDropsTheCallAndIsAnsweredAsUsual() throws Exception {
        addUnlock();
        addTool("news", List.of(), "play the news");
        Conversation conversation = new Conversation("chat");
        say(conversation, "unlock the front door", CALLER, true);

        assertEquals("Ok.", say(conversation, "play the news", CALLER, true));
        assertThrows(InterpretationException.class, () -> say(conversation, "yes", CALLER, true));

        verify(toolExecutor).call(eq("news"), any(), any(), eq(false));
        verify(toolExecutor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void confirmationExpires() throws Exception {
        addUnlock();
        Conversation conversation = new Conversation("chat");
        say(conversation, "unlock the front door", CALLER, true);

        when(clock.instant()).thenReturn(NOW.plus(ToolConfirmations.TIMEOUT));

        assertThrows(InterpretationException.class, () -> say(conversation, "yes", CALLER, true));
        verify(toolExecutor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void anotherUserCannotConfirm() throws Exception {
        addUnlock();
        Conversation conversation = new Conversation("chat");
        say(conversation, "unlock the front door", new ToolCaller(ToolSource.MODEL, "dan", Set.of(Role.USER), null),
                true);

        assertThrows(InterpretationException.class,
                () -> say(conversation, "yes", new ToolCaller(ToolSource.MODEL, "eve", Set.of(Role.USER), null), true));
        verify(toolExecutor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void aModelCannotConfirmTheCallOfASentence() throws Exception {
        addUnlock();
        Conversation conversation = new Conversation("chat");
        say(conversation, "unlock the front door", CALLER, true);
        conversation.addMessage(ConversationRole.USER, "yes");

        assertNull(confirmations.takeConfirmed(conversation, CALLER, Locale.ENGLISH));
        assertEquals(InterpreterReply.answer("The door is unlocked."), interpreter.interpret(Locale.ENGLISH,
                new InterpreterContext(conversation, tools, null, null, CALLER, true)));
    }

    @Test
    public void saysThatTheCallMustBeConfirmedWhenTheUserCannotReply() throws Exception {
        addUnlock();
        Conversation conversation = new Conversation("");

        assertEquals("Unlock needs your confirmation, which this request can't give.",
                say(conversation, "unlock the front door", CALLER, false));
        assertEquals(List.of(ConversationRole.USER, ConversationRole.OPENHAB),
                conversation.getMessages().stream().map(Conversation.Message::role).toList());

        assertThrows(InterpretationException.class, () -> say(conversation, "yes", CALLER, false));
        verify(toolExecutor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void saysThatTheCallMustBeConfirmedWithoutAConversation() throws Exception {
        addUnlock();

        assertEquals("Unlock needs your confirmation, which this request can't give.",
                interpreter.interpret(Locale.ENGLISH, "unlock the front door"));
        verify(toolExecutor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void stopsWhenAToolFails() throws Exception {
        addTool("radio", List.of(STATION), STATION_SENTENCE);
        outcome("radio", Status.FAILED, "Rule 'Play radio' failed.");
        Conversation conversation = new Conversation("chat");
        conversation.addMessage(ConversationRole.USER, "play Top Hits");

        UnrecoverableInterpretationException e = assertThrows(UnrecoverableInterpretationException.class,
                () -> interpreter.interpret(Locale.ENGLISH, new InterpreterContext(conversation, tools, null, null)));

        assertEquals("Rule 'Play radio' failed.", e.getMessage());
        Conversation.Message last = conversation.getLastMessage();
        assertNotNull(last);
        assertEquals(ConversationRole.TOOL_RETURN, last.role());
    }

    @Test
    public void skipsInvalidSentences() throws Exception {
        addTool("radio", List.of(STATION), "{anything}", "play {station}");

        assertThrows(InterpretationException.class, () -> interpreter.interpret(Locale.ENGLISH, "hello"));
        interpreter.interpret(Locale.ENGLISH, "play Top Hits");

        verify(toolExecutor).call(eq("radio"), any(), any(), anyBoolean());
    }

    @Test
    public void ignoresLocationNamesOfMoreThanOneItem() throws Exception {
        when(itemRegistry.getAll()).thenReturn(List.of(location("UpstairsBathroom", "Bathroom"),
                location("DownstairsBathroom", "Bathroom"), location("Kitchen", "Kitchen")));
        addTool("heat", List.of(), "warm up the {location}");

        assertThrows(InterpretationException.class,
                () -> interpreter.interpret(Locale.ENGLISH, "warm up the bathroom"));
        interpreter.interpret(Locale.ENGLISH, "warm up the kitchen");

        assertEquals("Kitchen", calledContext("heat").locationItem());
        assertEquals(Map.of(), calledInputs("heat"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "warm up the family room", "warm up the den", "warm up the cellar" })
    public void aHiddenLocationIsLikeAMissingOne(String text) {
        hide("FamilyRoom");
        addTool("heat", List.of(new ToolInput("location", ToolInputType.STRING, "the room", true)),
                "warm up the {location}");

        InterpretationException e = assertThrows(InterpretationException.class,
                () -> interpreter.interpret(Locale.ENGLISH, text));

        assertEquals("Sorry, I didn't get that.", e.getMessage());
        verifyNoInteractions(toolExecutor);
    }

    @Test
    public void aHiddenLocationIsNotTakenFromTheEndOfARequest() throws Exception {
        hide("Kitchen");
        addTool("radio", List.of(STATION), STATION_SENTENCE);

        interpreter.interpret(Locale.ENGLISH, "play Top Hits in the kitchen");

        assertEquals(Map.of("station", "Top Hits in the kitchen"), calledInputs("radio"));
        assertNull(calledContext("radio").locationItem());
    }

    @Test
    public void aHiddenLocationDoesNotTakeTheNameOfAnotherOne() throws Exception {
        when(itemRegistry.getAll()).thenReturn(
                List.of(location("UpstairsBathroom", "Bathroom"), location("DownstairsBathroom", "Bathroom")));
        hide("UpstairsBathroom");
        addTool("heat", List.of(), "warm up the {location}");

        interpreter.interpret(Locale.ENGLISH, "warm up the bathroom");

        assertEquals("DownstairsBathroom", calledContext("heat").locationItem());
    }

    @Test
    public void locationsAreCheckedForTheCallerOfTheRequest() throws Exception {
        ToolCaller eve = new ToolCaller(ToolSource.MODEL, "eve", Set.of(Role.USER), "dialog");
        ToolCaller asSentence = new ToolCaller(ToolSource.SENTENCE, "eve", Set.of(Role.USER), "dialog");
        when(itemPermissionResolver.isAccessible(any(), any())).thenReturn(false);
        when(itemPermissionResolver.isAccessible(argThat(item -> "Office".equals(item.getName())), eq(asSentence)))
                .thenReturn(true);
        addTool("heat", List.of(), "warm up the {location}");
        Conversation conversation = new Conversation("chat");

        assertThrows(InterpretationException.class, () -> say(conversation, "warm up the kitchen", eve, true));
        say(conversation, "warm up the office", eve, true);

        assertEquals("Office", calledContext("heat").locationItem());
    }

    private void hide(String itemName) {
        when(itemPermissionResolver.isAccessible(argThat(item -> itemName.equals(item.getName())), any()))
                .thenReturn(false);
    }

    private void addUnlock() {
        addTool("unlock", List.of(DOOR), "unlock the {door} door");
        outcome("unlock", Status.NEEDS_CONFIRMATION, "Unlock");
        when(toolExecutor.call(eq("unlock"), any(), any(), eq(true)))
                .thenReturn(new Outcome(Status.DONE, "The door is unlocked."));
    }

    private String say(Conversation conversation, String text, ToolCaller caller, boolean canReply) throws Exception {
        return ask(conversation, text, caller, canReply).text();
    }

    private InterpreterReply ask(Conversation conversation, String text, ToolCaller caller, boolean canReply)
            throws Exception {
        conversation.addMessage(ConversationRole.USER, text);
        return interpreter.interpret(Locale.ENGLISH,
                new InterpreterContext(conversation, tools, null, null, caller, canReply));
    }

    private static InterpreterContext context(String text, List<Tool> selected) throws Exception {
        Conversation conversation = new Conversation("chat");
        conversation.addMessage(ConversationRole.USER, text);
        return new InterpreterContext(conversation, selected, null, null);
    }

    private void addTool(String uid, List<ToolInput> inputs, String... sentences) {
        Tool tool = mock(Tool.class);
        when(tool.getUID()).thenReturn(uid);
        when(tool.getInputs(any())).thenReturn(inputs);
        when(tool.getSentences(any())).thenReturn(List.of(sentences));
        tools.add(tool);
    }

    private void outcome(String uid, Status status, String text) {
        when(toolExecutor.call(eq(uid), any(), any(), anyBoolean())).thenReturn(new Outcome(status, text));
    }

    @SuppressWarnings("unchecked")
    private Map<String, @Nullable Object> calledInputs(String uid) {
        ArgumentCaptor<Map<String, @Nullable Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(toolExecutor).call(eq(uid), captor.capture(), any(), eq(false));
        return captor.getValue();
    }

    private ToolContext calledContext(String uid) {
        ArgumentCaptor<ToolContext> captor = ArgumentCaptor.forClass(ToolContext.class);
        verify(toolExecutor).call(eq(uid), any(), captor.capture(), eq(false));
        return captor.getValue();
    }

    private static GroupItem location(String name, String label) {
        GroupItem item = new GroupItem(name);
        item.setLabel(label);
        item.addTag("Location");
        return item;
    }
}
