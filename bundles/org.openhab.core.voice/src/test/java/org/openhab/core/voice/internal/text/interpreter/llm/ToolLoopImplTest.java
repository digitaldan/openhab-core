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
package org.openhab.core.voice.internal.text.interpreter.llm;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.auth.Role;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolExecutor.Outcome;
import org.openhab.core.tool.ToolExecutor.Outcome.Status;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolSchemas;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.internal.text.interpreter.ToolConfirmations;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.InterpreterContext;
import org.openhab.core.voice.text.InterpreterReply;
import org.openhab.core.voice.text.UnrecoverableInterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationException;
import org.openhab.core.voice.text.conversation.ConversationRole;
import org.openhab.core.voice.text.conversation.ToolCall;
import org.openhab.core.voice.text.interpreter.llm.ChatModel;
import org.openhab.core.voice.text.interpreter.llm.ChatModelException;
import org.openhab.core.voice.text.interpreter.llm.ModelMessage;
import org.openhab.core.voice.text.interpreter.llm.ModelReply;
import org.openhab.core.voice.text.interpreter.llm.ModelRequest;
import org.openhab.core.voice.text.interpreter.llm.ModelTool;
import org.openhab.core.voice.text.interpreter.llm.ModelToolCall;

/**
 * Tests for {@link ToolLoopImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolLoopImplTest {

    private static final ToolCaller CALLER = ToolCaller.anonymous(ToolSource.MODEL, "kitchen-mic");
    private static final List<ToolInput> LIGHT_INPUTS = List.of(new ToolInput("level", ToolInputType.NUMBER, "", true));

    private final ToolExecutor executor = mock(ToolExecutor.class);
    private final ToolPermissions permissions = mock(ToolPermissions.class);
    private final MutableClock clock = new MutableClock();
    private final ToolLoopImpl loop = new ToolLoopImpl(executor, permissions, new ToolConfirmations(clock));
    private final ScriptedModel model = new ScriptedModel();
    private final Tool light = tool("light", LIGHT_INPUTS, ToolEffect.CHANGE);
    private final List<Tool> tools = List.of(light, tool("unlock", List.of(), ToolEffect.RISKY));

    private Conversation conversation = new Conversation("conv");

    @BeforeEach
    public void setUp() {
        when(permissions.check(any(), any())).thenReturn(ToolPermissions.Decision.ALLOW);
        when(executor.call(eq("light"), any(), any(), anyBoolean())).thenReturn(new Outcome(Status.DONE, "ok"));
        when(executor.call(eq("unlock"), any(), any(), eq(false)))
                .thenReturn(new Outcome(Status.NEEDS_CONFIRMATION, "Unlock"));
        when(executor.call(eq("unlock"), any(), any(), eq(true))).thenReturn(new Outcome(Status.DONE, "unlocked"));
    }

    @Test
    public void plainAnswerIsRecordedAndReturned() throws Exception {
        model.reply(new ModelReply("Hello", List.of(), "The user says hi."));

        assertThat(run("hi"), is("Hello"));

        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.THINKING, ConversationRole.OPENHAB)));
        assertThat(contents(), is(List.of("hi", "The user says hi.", "Hello")));
        ModelRequest request = model.requests.getFirst();
        assertThat(request.systemPrompt(),
                is("prompt\n\nIf you need an answer from the user, call the \"ask_user\" tool instead of writing the "
                        + "question as your reply."));
        assertThat(request.messages(), is(List.of(new ModelMessage.User("hi"))));
        assertThat(request.locale(), is(Locale.ENGLISH));
        assertThat(request.tools(),
                hasItem(new ModelTool("light", "light tool", ToolSchemas.toJsonSchema(LIGHT_INPUTS))));
        verifyNoInteractions(executor);
    }

    @Test
    public void toolCallIsMadeAndItsResultSentBack() throws Exception {
        ModelToolCall call = new ModelToolCall("c1", "light", Map.of("level", 50), "signature");
        model.reply(new ModelReply(null, List.of(call), null)).reply(new ModelReply("Done", List.of(), null));

        assertThat(run("turn on the light"), is("Done"));

        verify(executor).call("light", Map.of("level", 50),
                new ToolContext(CALLER, Locale.ENGLISH, "Kitchen", "conv", null), false);
        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN,
                ConversationRole.OPENHAB)));
        assertThat(contents().get(1), is(new ToolCall("light", Map.of("level", 50), "c1", "signature").toJson()));
        assertThat(contents().get(2), is("ok"));
        assertThat(model.requests.get(1).messages(), is(List.of(new ModelMessage.User("turn on the light"),
                new ModelMessage.ToolCalls(List.of(call)), new ModelMessage.ToolResult("c1", "light", "ok"))));
    }

    @Test
    public void unknownToolNameIsReportedToTheModel() throws Exception {
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "missing", Map.of(), null)), null))
                .reply(new ModelReply("Sorry", List.of(), null));

        assertThat(run("do something"), is("Sorry"));

        assertThat(model.requests.get(1).messages().getLast(),
                is(new ModelMessage.ToolResult("c1", "missing", "There is no tool 'missing'.")));
        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.OPENHAB)));
        verifyNoInteractions(executor);
    }

    @Test
    public void failedResultIsSentBackToTheModel() throws Exception {
        when(executor.call(eq("light"), any(), any(), anyBoolean()))
                .thenReturn(new Outcome(Status.FAILED, "Input 'level' must be a number."));
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", "x"), null)), null))
                .reply(new ModelReply("I could not do that.", List.of(), null));

        assertThat(run("turn on the light"), is("I could not do that."));

        assertThat(model.requests.get(1).messages().getLast(),
                is(new ModelMessage.ToolResult("c1", "light", "Input 'level' must be a number.")));
        assertThat(contents().get(2), is("Input 'level' must be a number."));
    }

    @Test
    public void stoppedResultEndsTheConversation() {
        when(executor.call(eq("light"), any(), any(), anyBoolean()))
                .thenReturn(new Outcome(Status.STOPPED, "Access denied."));
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", 50), null)), null));

        UnrecoverableInterpretationException e = assertThrows(UnrecoverableInterpretationException.class,
                () -> run("turn on the light"));

        assertThat(e.getMessage(), is("Access denied."));
        assertThat(model.requests, hasSize(1));
        assertThat(roles().getLast(), is(ConversationRole.TOOL_RETURN));
    }

    @Test
    public void confirmedCallIsMadeWhenTheUserSaysYes() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));

        assertThat(run("unlock the front door"), is("Should I run Unlock (door: front)?"));
        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN,
                ConversationRole.OPENHAB)));
        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));

        model.reply(new ModelReply("The door is unlocked.", List.of(), null));

        assertThat(run("Yes!"), is("The door is unlocked."));
        verify(executor).call("unlock", Map.of("door", "front"),
                new ToolContext(CALLER, Locale.ENGLISH, "Kitchen", "conv", null), true);
        assertThat(roles().subList(4, 8), is(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL,
                ConversationRole.TOOL_RETURN, ConversationRole.OPENHAB)));
        assertThat(contents().get(5), is(new ToolCall("unlock", Map.of("door", "front")).toJson()));
        assertThat(contents().get(6), is("unlocked"));
        ModelToolCall confirmed = new ModelToolCall("h00000005", "unlock", Map.of("door", "front"), null);
        List<ModelMessage> sent = model.requests.get(1).messages();
        assertThat(sent.subList(sent.size() - 3, sent.size()),
                is(List.of(new ModelMessage.User("Yes!"), new ModelMessage.ToolCalls(List.of(confirmed)),
                        new ModelMessage.ToolResult("h00000005", "unlock", "unlocked"))));
    }

    @Test
    public void questionWithoutInputsNamesTheTool() throws Exception {
        model.reply(unlock("c1", Map.of()));

        assertThat(reply("unlock the door"), is(InterpreterReply.question("Should I run Unlock?")));
    }

    @Test
    public void anotherDialogCannotConfirm() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes", ToolCaller.anonymous(ToolSource.MODEL, "bedroom-mic"));

        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes");
        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void anotherUserCannotConfirm() throws Exception {
        ToolCaller dan = new ToolCaller(ToolSource.MODEL, "dan", Set.of(Role.USER), null);
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door", dan);

        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes", new ToolCaller(ToolSource.MODEL, "eve", Set.of(Role.USER), null));

        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void confirmationIsDroppedByAnyOtherReply() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.reply(new ModelReply("OK, I won't.", List.of(), null));
        run("no");

        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes");
        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @ParameterizedTest
    @ValueSource(strings = { "yes, but the back door", "unlock the front door", "" })
    public void onlyAYesConfirms(String reply) throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.reply(new ModelReply("OK", List.of(), null));
        run(reply);

        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void repeatedRequestDoesNotConfirm() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.reply(unlock("c2", Map.of("door", "front")));
        assertThat(run("unlock the front door"), is("Should I run Unlock (door: front)?"));

        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void rewindingTheConversationInvalidatesTheConfirmation() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        conversation.removeSinceMessage(1);
        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes");

        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void confirmationMustDirectlyFollowTheQuestion() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        conversation.addMessage(ConversationRole.USER, "hmm");
        model.reply(new ModelReply("OK", List.of(), null));
        run("yes");

        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void callCanBeConfirmedAfterALongQuestionInADialog() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        clock.advance(Duration.ofSeconds(90));
        model.reply(new ModelReply("The door is unlocked.", List.of(), null));
        run("yes");

        verify(executor).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void confirmationExpires() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        clock.advance(ToolConfirmations.TIMEOUT);
        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes");
        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void callIsNotKeptWhenTheUserCannotReply() throws Exception {
        conversation = new Conversation("");
        model.reply(unlock("c1", Map.of("door", "front")));

        assertThat(run("unlock the front door", 5, CALLER, false),
                is("Unlock needs your confirmation, which this request can't give."));
        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN,
                ConversationRole.OPENHAB)));

        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes", 5, CALLER, false);
        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void confirmationIsNotSharedBetweenUnsavedConversations() throws Exception {
        conversation = new Conversation("");
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        conversation = new Conversation("");
        model.reply(new ModelReply("Yes to what?", List.of(), null));
        run("yes");
        verify(executor, never()).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void modelFailureAfterAConfirmedCallIsUnrecoverable() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.fail(new ChatModelException("The model is not reachable."));
        assertThrows(UnrecoverableInterpretationException.class, () -> run("yes"));

        verify(executor).call(eq("unlock"), any(), any(), eq(true));
        assertThat(roles().getLast(), is(ConversationRole.TOOL_RETURN));
    }

    @Test
    public void callerIsAlwaysAModelCaller() throws Exception {
        ToolCaller mcp = new ToolCaller(ToolSource.MCP, "dan", Set.of(Role.ADMIN), "client");
        ToolCaller asModel = new ToolCaller(ToolSource.MODEL, "dan", Set.of(Role.ADMIN), "client");
        model.reply(unlock("c1", Map.of()));

        run("unlock the door", mcp);

        verify(permissions, atLeastOnce()).check(any(), eq(asModel));
        verify(permissions, never()).check(any(), eq(mcp));
        verify(executor).call(eq("unlock"), any(),
                eq(new ToolContext(asModel, Locale.ENGLISH, "Kitchen", "conv", null)), eq(false));
    }

    @Test
    public void textSentWithToolCallsIsKept() throws Exception {
        ModelToolCall call = new ModelToolCall("c1", "light", Map.of("level", 50), null);
        model.reply(new ModelReply("Let me turn it on.", List.of(call), null))
                .reply(new ModelReply("Done", List.of(), null));

        assertThat(run("turn on the light"), is("Done"));

        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.OPENHAB, ConversationRole.TOOL_CALL,
                ConversationRole.TOOL_RETURN, ConversationRole.OPENHAB)));
        assertThat(contents().get(1), is("Let me turn it on."));
        assertThat(model.requests.get(1).messages(),
                is(List.of(new ModelMessage.User("turn on the light"), new ModelMessage.Assistant("Let me turn it on."),
                        new ModelMessage.ToolCalls(List.of(call)), new ModelMessage.ToolResult("c1", "light", "ok"))));
    }

    @Test
    public void textSentWithToolCallsInTheLastRoundIsTheAnswer() throws Exception {
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", 50), null)), null))
                .reply(new ModelReply("The light is on.",
                        List.of(new ModelToolCall("c2", "light", Map.of("level", 60), null)), null));

        assertThat(run("turn on the light", 2), is("The light is on."));

        verify(executor, never()).call(eq("light"), eq(Map.of("level", 60)), any(), anyBoolean());
        assertThat(roles().getLast(), is(ConversationRole.OPENHAB));
    }

    @Test
    public void runningOutOfRoundsThrowsWithoutMakingTheLastCalls() {
        when(light.getEffect()).thenReturn(ToolEffect.READ);
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", 50), null)), null))
                .reply(new ModelReply(null, List.of(new ModelToolCall("c2", "light", Map.of("level", 60), null)),
                        null));

        InterpretationException e = assertThrows(InterpretationException.class, () -> run("turn on the light", 2));

        assertThat(e, is(not(instanceOf(UnrecoverableInterpretationException.class))));
        assertThat(model.requests, hasSize(2));
        verify(executor).call(eq("light"), eq(Map.of("level", 50)), any(), anyBoolean());
        verify(executor, never()).call(eq("light"), eq(Map.of("level", 60)), any(), anyBoolean());
    }

    @Test
    public void runningOutOfRoundsAfterAChangeIsUnrecoverable() {
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", 50), null)), null))
                .reply(new ModelReply(null, List.of(new ModelToolCall("c2", "light", Map.of("level", 60), null)),
                        null));

        assertThrows(UnrecoverableInterpretationException.class, () -> run("turn on the light", 2));
        assertThat(roles().getLast(), is(ConversationRole.TOOL_RETURN));
    }

    @ParameterizedTest
    @CsvSource({ "CHANGE,DONE,true", "CHANGE,TIMED_OUT,true", "RISKY,DONE,true", "READ,DONE,false",
            "CHANGE,FAILED,true", "RISKY,FAILED,true", "READ,FAILED,false", "CHANGE,INVALID_INPUT,false",
            "CHANGE,DECLINED,false", "CHANGE,NOT_FOUND,false" })
    public void modelFailureAfterAToolCallIsUnrecoverableIfTheToolMayHaveChangedSomething(ToolEffect effect,
            Status status, boolean unrecoverable) {
        when(light.getEffect()).thenReturn(effect);
        when(executor.call(eq("light"), any(), any(), anyBoolean())).thenReturn(new Outcome(status, "result"));
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", 50), null)), null))
                .fail(new ChatModelException("The model is not reachable."));

        InterpretationException e = assertThrows(InterpretationException.class, () -> run("turn on the light"));

        assertThat(e instanceof UnrecoverableInterpretationException, is(unrecoverable));
        assertThat(roles(),
                is(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN)));
    }

    @Test
    public void modelExceptionThrowsRecoverableException() {
        ChatModelException failure = new ChatModelException("The model is not reachable.");
        model.fail(failure);

        InterpretationException e = assertThrows(InterpretationException.class, () -> run("hi"));

        assertThat(e, is(not(instanceOf(UnrecoverableInterpretationException.class))));
        assertThat(e.getCause(), is(failure));
        assertThat(roles(), is(List.of(ConversationRole.USER)));
    }

    @Test
    public void uncheckedModelExceptionThrowsRecoverableExceptionWithoutItsText() {
        NullPointerException failure = new NullPointerException("choices[0] is null");
        model.fail(failure);

        InterpretationException e = assertThrows(InterpretationException.class, () -> run("hi"));

        assertThat(e, is(not(instanceOf(UnrecoverableInterpretationException.class))));
        assertThat(e.getMessage(), is("The model failed."));
        assertThat(e.getCause(), is(failure));
        assertThat(roles(), is(List.of(ConversationRole.USER)));
    }

    @ParameterizedTest
    @CsvSource({ "CHANGE,true", "READ,false" })
    public void uncheckedModelExceptionAfterAToolCallIsUnrecoverableIfTheToolMayHaveChangedSomething(ToolEffect effect,
            boolean unrecoverable) {
        when(light.getEffect()).thenReturn(effect);
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "light", Map.of("level", 50), null)), null))
                .fail(new IllegalStateException("unexpected reply"));

        InterpretationException e = assertThrows(InterpretationException.class, () -> run("turn on the light"));

        assertThat(e instanceof UnrecoverableInterpretationException, is(unrecoverable));
        assertThat(e.getMessage(), is("The model failed."));
        assertThat(roles(),
                is(List.of(ConversationRole.USER, ConversationRole.TOOL_CALL, ConversationRole.TOOL_RETURN)));
    }

    @Test
    public void uncheckedModelExceptionAfterAConfirmedCallIsUnrecoverable() throws Exception {
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.fail(new NullPointerException());
        assertThrows(UnrecoverableInterpretationException.class, () -> run("yes"));

        verify(executor).call(eq("unlock"), any(), any(), eq(true));
    }

    @Test
    public void errorOfTheModelIsNotCaught() {
        StackOverflowError failure = new StackOverflowError();
        model.fail(failure);

        assertThat(assertThrows(StackOverflowError.class, () -> run("hi")), is(failure));
    }

    @Test
    public void onlyTheFirstCallsOfAReplyAreMade() throws Exception {
        int max = ToolLoopImpl.MAX_CALLS_PER_REPLY;
        List<ModelToolCall> calls = lightCalls(max + 2);
        model.reply(new ModelReply(null, calls, null)).reply(new ModelReply("Done", List.of(), null));

        assertThat(run("turn on all lights"), is("Done"));

        verify(executor, times(max)).call(eq("light"), any(), any(), eq(false));
        verify(executor, never()).call(eq("light"), eq(Map.of("level", max)), any(), anyBoolean());
        assertThat(roles(), hasSize(1 + 2 * max + 1));
        List<ModelMessage> sent = model.requests.get(1).messages();
        assertThat(sent.get(1), is(new ModelMessage.ToolCalls(calls)));
        List<ModelMessage> results = sent.subList(2, sent.size());
        assertThat(results, hasSize(calls.size()));
        assertThat(results.get(max - 1), is(new ModelMessage.ToolResult("c" + (max - 1), "light", "ok")));
        String notMade = "The call was not made, as more than 20 calls were requested at once.";
        assertThat(results.subList(max, results.size()),
                is(List.of(new ModelMessage.ToolResult("c" + max, "light", notMade),
                        new ModelMessage.ToolResult("c" + (max + 1), "light", notMade))));
    }

    @Test
    public void allCallsOfAReplyWithTheMostCallsAreMade() throws Exception {
        int max = ToolLoopImpl.MAX_CALLS_PER_REPLY;
        model.reply(new ModelReply(null, lightCalls(max), null)).reply(new ModelReply("Done", List.of(), null));

        run("turn on all lights");

        verify(executor, times(max)).call(eq("light"), any(), any(), eq(false));
        assertThat(model.requests.get(1).messages().getLast(),
                is(new ModelMessage.ToolResult("c" + (max - 1), "light", "ok")));
    }

    @Test
    public void everyRoundCanMakeTheMostCalls() throws Exception {
        int max = ToolLoopImpl.MAX_CALLS_PER_REPLY;
        model.reply(new ModelReply(null, lightCalls(max + 1), null)).reply(new ModelReply(null, lightCalls(1), null))
                .reply(new ModelReply("Done", List.of(), null));

        run("turn on all lights");

        verify(executor, times(max + 1)).call(eq("light"), any(), any(), eq(false));
    }

    @Test
    public void callsThatAreNotMadeAreNotLookedUp() throws Exception {
        int max = ToolLoopImpl.MAX_CALLS_PER_REPLY;
        List<ModelToolCall> calls = new ArrayList<>(lightCalls(max));
        calls.add(new ModelToolCall("c" + max, "missing", Map.of(), null));
        calls.add(new ModelToolCall("c" + (max + 1), "unlock", Map.of(), null));
        model.reply(new ModelReply(null, calls, null)).reply(new ModelReply("Done", List.of(), null));

        assertThat(reply("turn on all lights"), is(InterpreterReply.answer("Done")));

        verify(executor, never()).call(eq("unlock"), any(), any(), anyBoolean());
        String notMade = "The call was not made, as more than 20 calls were requested at once.";
        List<ModelMessage> sent = model.requests.get(1).messages();
        assertThat(sent.subList(sent.size() - 2, sent.size()),
                is(List.of(new ModelMessage.ToolResult("c" + max, "missing", notMade),
                        new ModelMessage.ToolResult("c" + (max + 1), "unlock", notMade))));
    }

    @Test
    public void questionIsNotAskedWhenACallWasNotMade() throws Exception {
        List<ModelToolCall> calls = new ArrayList<>();
        calls.add(new ModelToolCall("q", "ask_user", Map.of("question", "The hallway too?"), null));
        calls.addAll(lightCalls(ToolLoopImpl.MAX_CALLS_PER_REPLY));
        model.reply(new ModelReply(null, calls, null)).reply(new ModelReply("Done", List.of(), null));

        assertThat(reply("turn on all lights"), is(InterpreterReply.answer("Done")));

        verify(executor, times(ToolLoopImpl.MAX_CALLS_PER_REPLY - 1)).call(eq("light"), any(), any(), eq(false));
        assertThat(contents(), not(hasItem("The hallway too?")));
    }

    @Test
    public void longToolResultIsCutBeforeItIsStoredAndSentBack() throws Exception {
        String cut = "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH) + "\n[truncated]";
        when(executor.call(eq("light"), any(), any(), anyBoolean()))
                .thenReturn(new Outcome(Status.DONE, "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH + 1)));
        model.reply(new ModelReply(null, lightCalls(1), null)).reply(new ModelReply("Done", List.of(), null))
                .reply(new ModelReply("Yes.", List.of(), null));

        run("turn on the light");
        run("is it on?");

        assertThat(contents().get(2), is(cut));
        assertThat(model.requests.get(1).messages().getLast(), is(new ModelMessage.ToolResult("c0", "light", cut)));
        assertThat(model.requests.get(2).messages().get(2), is(new ModelMessage.ToolResult("c0", "light", cut)));
    }

    @Test
    public void toolResultOfTheMaximumLengthIsKept() throws Exception {
        String result = "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH);
        when(executor.call(eq("light"), any(), any(), anyBoolean())).thenReturn(new Outcome(Status.DONE, result));
        model.reply(new ModelReply(null, lightCalls(1), null)).reply(new ModelReply("Done", List.of(), null));

        run("turn on the light");

        assertThat(contents().get(2), is(result));
        assertThat(model.requests.get(1).messages().getLast(), is(new ModelMessage.ToolResult("c0", "light", result)));
    }

    @Test
    public void longToolResultIsNotCutInsideACharacter() throws Exception {
        String start = "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH - 1);
        when(executor.call(eq("light"), any(), any(), anyBoolean()))
                .thenReturn(new Outcome(Status.DONE, start + "\uD83D\uDCA1 and more"));
        model.reply(new ModelReply(null, lightCalls(1), null)).reply(new ModelReply("Done", List.of(), null));

        run("turn on the light");

        assertThat(contents().get(2), is(start + "\n[truncated]"));
    }

    @Test
    public void longResultOfAConfirmedCallIsCut() throws Exception {
        String cut = "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH) + "\n[truncated]";
        when(executor.call(eq("unlock"), any(), any(), eq(true)))
                .thenReturn(new Outcome(Status.DONE, "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH + 500)));
        model.reply(unlock("c1", Map.of("door", "front")));
        run("unlock the front door");

        model.reply(new ModelReply("The door is unlocked.", List.of(), null));
        run("yes");

        assertThat(contents().get(6), is(cut));
        assertThat(model.requests.get(1).messages().getLast(),
                is(new ModelMessage.ToolResult("h00000005", "unlock", cut)));
    }

    @Test
    public void longStoredToolResultIsCutWhenItIsReplayed() throws Exception {
        conversation.addMessage(ConversationRole.USER, "turn on the light");
        conversation.addMessage(ConversationRole.TOOL_CALL, new ToolCall("light", Map.of("level", "50")).toJson());
        conversation.addMessage(ConversationRole.TOOL_RETURN, "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH + 1));
        conversation.addMessage(ConversationRole.OPENHAB, "Done");
        model.reply(new ModelReply("It is on.", List.of(), null));

        run("is it on?");

        assertThat(model.requests.getFirst().messages().get(2), is(new ModelMessage.ToolResult("h00000001", "light",
                "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH) + "\n[truncated]")));
    }

    @Test
    public void longStoppedResultIsCut() {
        when(executor.call(eq("light"), any(), any(), anyBoolean()))
                .thenReturn(new Outcome(Status.STOPPED, "x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH + 1)));
        model.reply(new ModelReply(null, lightCalls(1), null));

        UnrecoverableInterpretationException e = assertThrows(UnrecoverableInterpretationException.class,
                () -> run("turn on the light"));

        assertThat(e.getMessage(), is("x".repeat(ToolLoopImpl.MAX_RESULT_LENGTH) + "\n[truncated]"));
    }

    @Test
    public void historyIsReplayedWithPairedStableIds() throws Exception {
        conversation.addMessage(ConversationRole.USER, "turn on the light");
        conversation.addMessage(ConversationRole.THINKING, "I should use the light tool.");
        conversation.addMessage(ConversationRole.TOOL_CALL, new ToolCall("light", Map.of("level", "50")).toJson());
        conversation.addMessage(ConversationRole.TOOL_RETURN, "ok");
        conversation.addMessage(ConversationRole.OPENHAB, "Done");
        model.reply(new ModelReply("It is on.", List.of(), null)).reply(new ModelReply("Yes.", List.of(), null));

        run("is it on?");
        run("are you sure?");

        ModelToolCall call = new ModelToolCall("h00000002", "light", Map.of("level", "50"), null);
        List<ModelMessage> history = List.of(new ModelMessage.User("turn on the light"),
                new ModelMessage.ToolCalls(List.of(call), "I should use the light tool."),
                new ModelMessage.ToolResult("h00000002", "light", "ok"), new ModelMessage.Assistant("Done"),
                new ModelMessage.User("is it on?"));
        assertThat(model.requests.get(0).messages(), is(history));
        assertThat(model.requests.get(1).messages().subList(0, history.size()), is(history));
    }

    @Test
    public void thinkingGoesWithTheFirstMessageOfItsReply() throws Exception {
        ModelToolCall call = new ModelToolCall("c1", "light", Map.of("level", 50), null);
        model.reply(new ModelReply(null, List.of(call), "use the light tool"))
                .reply(new ModelReply("Turning it on.", List.of(call), "once more"))
                .reply(new ModelReply("Done", List.of(), null));

        run("turn on the light");

        assertThat(model.requests.get(1).messages().get(1),
                is(new ModelMessage.ToolCalls(List.of(call), "use the light tool")));
        List<ModelMessage> sent = model.requests.get(2).messages();
        assertThat(sent.subList(3, 5), is(List.of(new ModelMessage.Assistant("Turning it on.", "once more"),
                new ModelMessage.ToolCalls(List.of(call)))));
    }

    @Test
    public void thinkingOfAReplyThatIsNotStoredIsNotSentWithALaterReply() throws Exception {
        model.reply(new ModelReply(null, List.of(new ModelToolCall("c1", "missing", Map.of(), null)), "use missing"))
                .reply(new ModelReply(null, ask(" ").toolCalls(), "ask something"))
                .reply(new ModelReply("Sorry", List.of(), null)).reply(new ModelReply("Hello", List.of(), null));

        run("do something");
        run("hi");

        assertThat(model.requests.get(1).messages().get(1),
                is(new ModelMessage.ToolCalls(List.of(new ModelToolCall("c1", "missing", Map.of(), null)),
                        "use missing")));
        assertThat(contents(), is(List.of("do something", "Sorry", "hi", "Hello")));
        assertThat(model.requests.getLast().messages().get(1), is(new ModelMessage.Assistant("Sorry")));
    }

    @Test
    public void thinkingIsStoredBeforeTheQuestion() throws Exception {
        model.reply(new ModelReply(null, ask("Which room?").toolCalls(), "the room is missing"));

        run("turn on the light");

        assertThat(contents(), is(List.of("turn on the light", "the room is missing", "Which room?")));
        assertThat(roles().get(1), is(ConversationRole.THINKING));
    }

    @Test
    public void historyGroupsTheCallsOfOneReplyWithTheirThinking() throws Exception {
        ModelToolCall first = new ModelToolCall("c1", "light", Map.of("level", "10"), null);
        ModelToolCall second = new ModelToolCall("c2", "light", Map.of("level", "20"), null);
        ModelToolCall later = new ModelToolCall("c3", "light", Map.of("level", "30"), null);
        model.reply(new ModelReply(null, List.of(first, second), "both lights"))
                .reply(new ModelReply(null, List.of(later), null)).reply(new ModelReply("Done", List.of(), "all set"))
                .reply(new ModelReply("Yes.", List.of(), null));

        run("dim the lights");
        run("are they dim?");

        assertThat(model.requests.get(3).messages(), is(List.of(new ModelMessage.User("dim the lights"),
                new ModelMessage.ToolCalls(List.of(first, second), "both lights"),
                new ModelMessage.ToolResult("c1", "light", "ok"), new ModelMessage.ToolResult("c2", "light", "ok"),
                new ModelMessage.ToolCalls(List.of(later)), new ModelMessage.ToolResult("c3", "light", "ok"),
                new ModelMessage.Assistant("Done", "all set"), new ModelMessage.User("are they dim?"))));
    }

    @Test
    public void historyKeepsTheIdAndDataOfTheModel() throws Exception {
        ModelToolCall call = new ModelToolCall("call_abc", "light", Map.of("level", "50"), "signature");
        model.reply(new ModelReply(null, List.of(call), null)).reply(new ModelReply("Done", List.of(), null))
                .reply(new ModelReply("It is on.", List.of(), null));

        run("turn on the light");
        run("is it on?");

        assertThat(model.requests.get(2).messages(),
                is(List.of(new ModelMessage.User("turn on the light"), new ModelMessage.ToolCalls(List.of(call)),
                        new ModelMessage.ToolResult("call_abc", "light", "ok"), new ModelMessage.Assistant("Done"),
                        new ModelMessage.User("is it on?"))));
    }

    @Test
    public void historySkipsIncompleteAndInvalidToolCalls() throws Exception {
        Instant now = Instant.now();
        conversation = new Conversation("conv", now, now,
                List.of(new Conversation.Message(3, ConversationRole.TOOL_RETURN, "ok"),
                        new Conversation.Message(4, ConversationRole.OPENHAB, "Done"),
                        new Conversation.Message(5, ConversationRole.USER, "hi"),
                        new Conversation.Message(6, ConversationRole.TOOL_CALL, "not json"),
                        new Conversation.Message(7, ConversationRole.TOOL_RETURN, "ok"),
                        new Conversation.Message(8, ConversationRole.TOOL_CALL, "{\"tool\":\"light\",\"params\":{}}"),
                        new Conversation.Message(9, ConversationRole.OPENHAB, "Done")));
        model.reply(new ModelReply("Hello", List.of(), null));

        run("hello");

        assertThat(model.requests.getFirst().messages(), is(List.of(new ModelMessage.User("hi"),
                new ModelMessage.Assistant("Done"), new ModelMessage.User("hello"))));
    }

    @Test
    public void deniedToolsAreNotOffered() throws Exception {
        when(permissions.check(argThat(tool -> "unlock".equals(tool.getUID())), any()))
                .thenReturn(ToolPermissions.Decision.DENY);
        model.reply(new ModelReply("Hello", List.of(), null));

        run("hi");

        assertThat(model.requests.getFirst().tools().stream().map(ModelTool::name).toList(),
                is(List.of("light", "ask_user")));
    }

    @Test
    public void modelAsksTheUserAndGetsTheAnswer() throws Exception {
        model.reply(ask("Which room?")).reply(new ModelReply("Done", List.of(), null));

        assertThat(reply("turn on the light"), is(InterpreterReply.question("Which room?")));
        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.OPENHAB)));

        assertThat(reply("the kitchen"), is(InterpreterReply.answer("Done")));
        assertThat(model.requests.get(1).messages(), is(List.of(new ModelMessage.User("turn on the light"),
                new ModelMessage.Assistant("Which room?"), new ModelMessage.User("the kitchen"))));
        verifyNoInteractions(executor);
    }

    @Test
    public void questionIsAskedAfterTheOtherCallsOfTheReply() throws Exception {
        ModelToolCall question = new ModelToolCall("c1", "ask_user", Map.of("question", "The hallway too?"), null);
        ModelToolCall call = new ModelToolCall("c2", "light", Map.of("level", 50), null);
        model.reply(new ModelReply("One moment.", List.of(question, call), null));

        assertThat(reply("turn on the light"), is(InterpreterReply.question("One moment.\n\nThe hallway too?")));

        verify(executor).call(eq("light"), any(), any(), eq(false));
        assertThat(roles(), is(List.of(ConversationRole.USER, ConversationRole.OPENHAB, ConversationRole.TOOL_CALL,
                ConversationRole.TOOL_RETURN, ConversationRole.OPENHAB)));
        assertThat(contents().get(1), is("One moment."));
        assertThat(contents().getLast(), is("The hallway too?"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "I found a ceiling lamp and a desk lamp.",
            "I found a ceiling lamp and a desk lamp.\n\nWhich one?" })
    public void textSentWithAQuestionReachesTheUser(String text) throws Exception {
        String expected = "I found a ceiling lamp and a desk lamp.\n\nWhich one?";
        model.reply(new ModelReply(text, ask("Which one?").toolCalls(), "two lamps"))
                .reply(new ModelReply("Done", List.of(), null));

        assertThat(reply("turn on the light"), is(InterpreterReply.question(expected)));
        assertThat(contents(), is(List.of("turn on the light", "two lamps", expected)));

        run("the desk lamp");
        assertThat(model.requests.get(1).messages().get(1), is(new ModelMessage.Assistant(expected, "two lamps")));
    }

    @Test
    public void textSentWithACallToConfirmReachesTheUser() throws Exception {
        model.reply(new ModelReply("The alarm is still on.", unlock("c1", Map.of("door", "front")).toolCalls(), null))
                .reply(new ModelReply("The door is unlocked.", List.of(), null));

        assertThat(reply("unlock the front door"),
                is(InterpreterReply.question("The alarm is still on.\n\nShould I run Unlock (door: front)?")));
        assertThat(contents().get(1), is("The alarm is still on."));
        assertThat(contents().getLast(), is("Should I run Unlock (door: front)?"));

        run("yes");
        verify(executor).call(eq("unlock"), eq(Map.of("door", "front")), any(), eq(true));
    }

    @Test
    public void textSentWithACallThatCannotBeConfirmedReachesTheUser() throws Exception {
        model.reply(new ModelReply("The alarm is still on.", unlock("c1", Map.of()).toolCalls(), null));

        assertThat(run("unlock the door", 5, CALLER, false),
                is("The alarm is still on.\n\nUnlock needs your confirmation, which this request can't give."));
        assertThat(contents().getLast(), is("Unlock needs your confirmation, which this request can't give."));
    }

    @Test
    public void questionIsAskedInTheLastRound() throws Exception {
        ModelToolCall question = new ModelToolCall("c1", "ask_user", Map.of("question", "Which room?"), null);
        model.reply(new ModelReply("Which room?", List.of(question), null));

        assertThat(reply("turn on the light", 1, CALLER, true), is(InterpreterReply.question("Which room?")));

        assertThat(contents(), is(List.of("turn on the light", "Which room?")));
    }

    @ParameterizedTest
    @EnumSource(value = Status.class, names = { "FAILED", "INVALID_INPUT", "TIMED_OUT", "DECLINED", "NOT_FOUND" })
    public void questionIsNotAskedWhenAnotherCallFails(Status status) throws Exception {
        when(executor.call(eq("light"), any(), any(), anyBoolean())).thenReturn(new Outcome(status, "no light"));
        ModelToolCall question = new ModelToolCall("c1", "ask_user", Map.of("question", "The hallway too?"), null);
        ModelToolCall call = new ModelToolCall("c2", "light", Map.of("level", 50), null);
        model.reply(new ModelReply(null, List.of(question, call), null))
                .reply(new ModelReply("The light does not work.", List.of(), null));

        assertThat(reply("turn on the light"), is(InterpreterReply.answer("The light does not work.")));

        assertThat(model.requests.get(1).messages(),
                is(List.of(new ModelMessage.User("turn on the light"),
                        new ModelMessage.ToolCalls(List.of(question, call)),
                        new ModelMessage.ToolResult("c1", "ask_user",
                                "The question was not asked, as another call failed."),
                        new ModelMessage.ToolResult("c2", "light", "no light"))));
        assertThat(contents(), not(hasItem("The hallway too?")));
    }

    @Test
    public void questionIsNotAskedNextToAnUnknownTool() throws Exception {
        ModelToolCall unknown = new ModelToolCall("c1", "missing", Map.of(), null);
        ModelToolCall question = new ModelToolCall("c2", "ask_user", Map.of("question", "Which room?"), null);
        model.reply(new ModelReply(null, List.of(unknown, question), null))
                .reply(new ModelReply("Sorry", List.of(), null));

        assertThat(reply("turn on the light"), is(InterpreterReply.answer("Sorry")));

        assertThat(model.requests.get(1).messages().subList(2, 4), is(List.of(
                new ModelMessage.ToolResult("c1", "missing", "There is no tool 'missing'."),
                new ModelMessage.ToolResult("c2", "ask_user", "The question was not asked, as another call failed."))));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "One moment." })
    public void questionIsNotAskedInTheLastRoundWhenAnotherCallIsDropped(String text) {
        ModelToolCall call = new ModelToolCall("c1", "light", Map.of("level", 50), null);
        ModelToolCall question = new ModelToolCall("c2", "ask_user", Map.of("question", "The hallway too?"), null);
        model.reply(new ModelReply(text, List.of(call, question), "thinking"));

        InterpretationException e = assertThrows(InterpretationException.class,
                () -> reply("turn on the light", 1, CALLER, true));

        assertThat(e, is(not(instanceOf(UnrecoverableInterpretationException.class))));
        verifyNoInteractions(executor);
        assertThat(contents(), is(List.of("turn on the light")));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void confirmationWinsOverAQuestion(boolean questionFirst) throws Exception {
        ModelToolCall question = new ModelToolCall("c1", "ask_user", Map.of("question", "The hallway too?"), null);
        ModelToolCall unlock = new ModelToolCall("c2", "unlock", Map.of("door", "front"), null);
        model.reply(new ModelReply(null, questionFirst ? List.of(question, unlock) : List.of(unlock, question), null))
                .reply(new ModelReply("The door is unlocked.", List.of(), null));

        assertThat(reply("unlock the front door"), is(InterpreterReply.question("Should I run Unlock (door: front)?")));
        assertThat(contents(), not(hasItem("The hallway too?")));

        assertThat(reply("yes"), is(InterpreterReply.answer("The door is unlocked.")));
        verify(executor).call(eq("unlock"), any(), any(), eq(false));
        verify(executor).call(eq("unlock"), eq(Map.of("door", "front")), any(), eq(true));
        verifyNoMoreInteractions(executor);
        assertThat(contents(), not(hasItem("The hallway too?")));
    }

    @Test
    public void missingQuestionIsReportedToTheModel() throws Exception {
        model.reply(ask(" ")).reply(new ModelReply("Done", List.of(), null));

        assertThat(reply("turn on the light"), is(InterpreterReply.answer("Done")));

        assertThat(model.requests.get(1).messages().getLast(),
                is(new ModelMessage.ToolResult("c1", "ask_user", "Missing required input 'question'.")));
    }

    @Test
    public void askingIsNotOfferedWhenTheUserCannotReply() throws Exception {
        model.reply(new ModelReply("Hello", List.of(), null));

        run("hi", 5, CALLER, false);

        assertThat(model.requests.getFirst().systemPrompt(), is("prompt"));
        assertThat(model.requests.getFirst().tools().stream().map(ModelTool::name).toList(),
                is(List.of("light", "unlock")));
    }

    @Test
    public void askingIsNotOfferedWithoutOtherTools() throws Exception {
        when(permissions.check(any(), any())).thenReturn(ToolPermissions.Decision.DENY);
        model.reply(new ModelReply("Hello", List.of(), null));

        run("hi");

        assertThat(model.requests.getFirst().systemPrompt(), is("prompt"));
        assertThat(model.requests.getFirst().tools(), is(List.of()));
    }

    private static List<ModelToolCall> lightCalls(int count) {
        List<ModelToolCall> calls = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            calls.add(new ModelToolCall("c" + i, "light", Map.of("level", i), null));
        }
        return calls;
    }

    private static ModelReply ask(String question) {
        return new ModelReply(null, List.of(new ModelToolCall("c1", "ask_user", Map.of("question", question), null)),
                null);
    }

    private String run(String text) throws InterpretationException {
        return run(text, 5, CALLER);
    }

    private String run(String text, int maxRounds) throws InterpretationException {
        return run(text, maxRounds, CALLER);
    }

    private String run(String text, ToolCaller caller) throws InterpretationException {
        return run(text, 5, caller);
    }

    private String run(String text, int maxRounds, ToolCaller caller) throws InterpretationException {
        return run(text, maxRounds, caller, true);
    }

    private String run(String text, int maxRounds, ToolCaller caller, boolean canReply) throws InterpretationException {
        return reply(text, maxRounds, caller, canReply).text();
    }

    private InterpreterReply reply(String text) throws InterpretationException {
        return reply(text, 5, CALLER, true);
    }

    private InterpreterReply reply(String text, int maxRounds, ToolCaller caller, boolean canReply)
            throws InterpretationException {
        try {
            conversation.addMessage(ConversationRole.USER, text);
        } catch (ConversationException e) {
            throw new IllegalStateException(e);
        }
        return loop.run(model, new InterpreterContext(conversation, tools, "Kitchen", "prompt", caller, canReply),
                Locale.ENGLISH, maxRounds);
    }

    private List<ConversationRole> roles() {
        return conversation.getMessages().stream().map(Conversation.Message::role).toList();
    }

    private List<String> contents() {
        return conversation.getMessages().stream().map(Conversation.Message::content).toList();
    }

    private static ModelReply unlock(String id, Map<String, @Nullable Object> arguments) {
        return new ModelReply(null, List.of(new ModelToolCall(id, "unlock", arguments, null)), null);
    }

    private static Tool tool(String uid, List<ToolInput> inputs, ToolEffect effect) {
        Tool tool = mock(Tool.class);
        when(tool.getUID()).thenReturn(uid);
        when(tool.getDescription(any())).thenReturn(uid + " tool");
        when(tool.getInputs(any())).thenReturn(inputs);
        when(tool.getEffect()).thenReturn(effect);
        return tool;
    }

    private static class ScriptedModel implements ChatModel {

        private final Deque<Object> script = new ArrayDeque<>();
        private final List<ModelRequest> requests = new ArrayList<>();

        ScriptedModel reply(ModelReply reply) {
            script.add(reply);
            return this;
        }

        ScriptedModel fail(Throwable failure) {
            script.add(failure);
            return this;
        }

        @Override
        public ModelReply send(ModelRequest request) throws ChatModelException {
            requests.add(request);
            Object next = script.poll();
            if (next instanceof ChatModelException exception) {
                throw exception;
            }
            if (next instanceof RuntimeException exception) {
                throw exception;
            }
            if (next instanceof Error error) {
                throw error;
            }
            if (next instanceof ModelReply reply) {
                return reply;
            }
            throw new AssertionError("No reply scripted for request " + requests.size());
        }
    }

    private static class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-12-20T12:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(@Nullable ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
