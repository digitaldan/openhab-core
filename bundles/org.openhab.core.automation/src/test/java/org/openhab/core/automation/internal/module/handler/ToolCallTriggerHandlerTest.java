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
package org.openhab.core.automation.internal.module.handler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleRunResult;
import org.openhab.core.automation.RuleRunResult.Outcome;
import org.openhab.core.automation.RuleToolCall;
import org.openhab.core.automation.handler.TriggerHandlerCallback;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolDeclinedException;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.ToolSource;

/**
 * Tests for {@link ToolCallTriggerHandler}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolCallTriggerHandlerTest {

    private static final String RULE_UID = "radio";
    private static final String TRIGGER_ID = "tool";
    private static final Rule RULE = RuleBuilder.create(RULE_UID).withName("Play radio").withTags("Media").build();
    private static final ToolContext MODEL_CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, "dialog"),
            null);
    private static final ToolContext SENTENCE_CONTEXT = new ToolContext(ToolCaller.anonymous(ToolSource.SENTENCE, null),
            null, "Kitchen", null, "play jazz in the kitchen");

    private final RuleToolProvider provider = mock(RuleToolProvider.class);
    private final TriggerHandlerCallback callback = mock(TriggerHandlerCallback.class);

    @Test
    public void parsesInputs() {
        Tool tool = createTool(Map.of("inputs", List.of("station | string | true | the station to play",
                "volume | integer | false", "loud | boolean", "level|number|required|the level | in percent", "note")));

        assertEquals(List.of(new ToolInput("station", ToolInputType.STRING, "the station to play", true),
                new ToolInput("volume", ToolInputType.INTEGER, "", false),
                new ToolInput("loud", ToolInputType.BOOLEAN, "", false),
                new ToolInput("level", ToolInputType.NUMBER, "the level | in percent", true),
                new ToolInput("note", ToolInputType.STRING, "", false)), tool.getInputs(null));
    }

    @Test
    public void parsesInputsWrittenAsOneText() {
        Tool tool = createTool(Map.of("inputs", "station | string | true\n\n  volume | integer | optional  \r\n"));

        assertEquals(List.of(new ToolInput("station", ToolInputType.STRING, "", true),
                new ToolInput("volume", ToolInputType.INTEGER, "", false)), tool.getInputs(null));
    }

    @ParameterizedTest
    @ValueSource(strings = { "station | text", "station | string | yes", "1st", "my station", "toolCall", "ctx",
            "ruleUID", "a | string\na | integer" })
    public void rejectsInvalidInputs(String inputs) {
        assertThrows(IllegalArgumentException.class, () -> createHandler(Map.of("inputs", inputs)));
    }

    @Test
    public void addsPlaceholdersOfSentencesAsTextInputs() {
        Tool tool = createTool(Map.of("inputs", List.of("volume | integer | true"), "sentences",
                List.of("play {station} [at {volume}] [in the {location}]", "play {station} loud")));

        assertEquals(List.of(new ToolInput("volume", ToolInputType.INTEGER, "", true),
                new ToolInput("station", ToolInputType.STRING, "", false)), tool.getInputs(null));
        assertEquals(List.of("play {station} [at {volume}] [in the {location}]", "play {station} loud"),
                tool.getSentences(null));
    }

    @Test
    public void rejectsInvalidSentences() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> createHandler(Map.of("sentences", List.of("play {station}", "play [the"))));

        assertTrue(String.valueOf(e.getMessage()).contains("play [the"), e.getMessage());
    }

    @Test
    public void describesTheRule() {
        Tool tool = createTool(Map.of("description", " Plays a radio station. ", "effect", "risky"));

        assertEquals("rule:radio", tool.getUID());
        assertEquals("Play radio", tool.getLabel(null));
        assertEquals("Plays a radio station.", tool.getDescription(null));
        assertEquals(ToolEffect.RISKY, tool.getEffect());
        assertEquals(Set.of("Media"), tool.getTags());
        assertEquals(List.of(), tool.getInputs(null));
        assertEquals(List.of(), tool.getSentences(null));
    }

    @Test
    public void fallsBackToTheRuleDescriptionAndUid() {
        Tool tool = createHandler(Map.of())
                .createTool(RuleBuilder.create("unnamed").withDescription("Does something").build());

        assertEquals("unnamed", tool.getLabel(null));
        assertEquals("Does something", tool.getDescription(null));
        assertEquals(ToolEffect.CHANGE, tool.getEffect());
    }

    @Test
    public void rejectsAnUnknownEffect() {
        assertThrows(IllegalArgumentException.class, () -> createHandler(Map.of("effect", "dangerous")));
    }

    @Test
    public void usesTheAccessOfTheGroupByDefault() {
        assertEquals(ToolGroupRegistry.RULE_TOOLS, createTool(Map.of()).getGroup());
        assertNull(createTool(Map.of()).getAccess());
        assertNull(createTool(Map.of("access", " ")).getAccess());
    }

    @ParameterizedTest
    @EnumSource(ToolAccess.class)
    public void hasTheAccessOfTheTrigger(ToolAccess access) {
        assertEquals(access, createTool(Map.of("access", access.name())).getAccess());
        assertEquals(access, createTool(Map.of("access", access.name().toLowerCase(Locale.ROOT))).getAccess());
    }

    @ParameterizedTest
    @ValueSource(strings = { "everybody", "false", "[EVERYONE]", "EVERYONE, USERS" })
    public void isOffWhenItsAccessIsUnknown(String access) {
        assertEquals(ToolAccess.OFF, createTool(Map.of("access", access)).getAccess());
    }

    @Test
    public void addsItsToolUntilDisposed() {
        ToolCallTriggerHandler handler = createHandler(Map.of());
        handler.setCallback(callback);

        verify(provider).add(RULE_UID, handler);

        handler.dispose();

        verify(provider).remove(RULE_UID, handler);
    }

    @Test
    public void runsTheRuleWithTheInputsAsTriggerOutputs() throws Exception {
        Tool tool = activeTool(Map.of("inputs", List.of("station | string | true")));
        runReturns(Outcome.COMPLETED, Map.of(), null);

        assertEquals(ToolCallTriggerHandler.DEFAULT_REPLY, tool.call(Map.of("station", "Jazz"), SENTENCE_CONTEXT));

        Map<String, @Nullable Object> outputs = runOutputs();
        assertEquals("Jazz", outputs.get("tool.station"));
        assertEquals("play jazz in the kitchen", outputs.get("tool.text"));
        assertEquals("Kitchen", outputs.get("tool.location"));
        RuleToolCall call = (RuleToolCall) outputs.get("tool.toolCall");
        assertNotNull(call);
        assertEquals(Map.of("station", "Jazz"), call.getInputs());
        assertEquals("play jazz in the kitchen", call.getText());
        assertEquals("Kitchen", call.getLocation());
    }

    @Test
    public void addsNoTextOrLocationForOtherCalls() throws Exception {
        Tool tool = activeTool(Map.of());
        runReturns(Outcome.COMPLETED, Map.of(), null);

        tool.call(Map.of(), MODEL_CONTEXT);

        assertEquals(Set.of("tool.toolCall"), runOutputs().keySet());
    }

    @Test
    public void letsAnInputWinOverTheText() throws Exception {
        Tool tool = activeTool(Map.of("inputs", List.of("text")));
        runReturns(Outcome.COMPLETED, Map.of(), null);

        tool.call(Map.of("text", "mine"), SENTENCE_CONTEXT);

        assertEquals("mine", runOutputs().get("tool.text"));
    }

    @Test
    public void returnsTheReplyOfTheRule() throws Exception {
        Tool tool = activeTool(Map.of());
        when(callback.runAsyncWithResult(any(), anyBoolean(), any())).thenAnswer(invocation -> {
            toolCall(invocation.getArgument(2)).reply("Playing jazz");
            return completed(Outcome.COMPLETED, Map.of("script.result", "Other"), null);
        });

        assertEquals("Playing jazz", tool.call(Map.of(), MODEL_CONTEXT));
    }

    @Test
    public void returnsTextReturnedByOneAction() throws Exception {
        Tool tool = activeTool(Map.of());
        runReturns(Outcome.COMPLETED, Map.of("script.result", "Playing jazz", "other.result", 42), null);

        assertEquals("Playing jazz", tool.call(Map.of(), MODEL_CONTEXT));
    }

    @Test
    public void ignoresTextReturnedByMoreThanOneAction() throws Exception {
        Tool tool = activeTool(Map.of());
        runReturns(Outcome.COMPLETED, Map.of("first.result", "One", "second.result", "Two"), null);

        assertEquals(ToolCallTriggerHandler.DEFAULT_REPLY, tool.call(Map.of(), MODEL_CONTEXT));
    }

    @Test
    public void declinesWhenTheRuleDeclines() {
        Tool tool = activeTool(Map.of());
        when(callback.runAsyncWithResult(any(), anyBoolean(), any())).thenAnswer(invocation -> {
            toolCall(invocation.getArgument(2)).decline();
            return completed(Outcome.COMPLETED, Map.of(), null);
        });

        assertThrows(ToolDeclinedException.class, () -> tool.call(Map.of(), SENTENCE_CONTEXT));
    }

    @ParameterizedTest
    @ValueSource(strings = { "CONDITIONS_NOT_MET", "NOT_RUN" })
    public void declinesWhenTheRuleDoesNotRunItsActions(String outcome) {
        Tool tool = activeTool(Map.of());
        runReturns(Outcome.valueOf(outcome), Map.of(), null);

        assertThrows(ToolDeclinedException.class, () -> tool.call(Map.of(), SENTENCE_CONTEXT));
    }

    @Test
    public void declinesWhenTheRuleIsNotActive() {
        Tool tool = createTool(Map.of());

        assertThrows(ToolDeclinedException.class, () -> tool.call(Map.of(), SENTENCE_CONTEXT));
    }

    @Test
    public void failsWhenTheRuleFails() {
        Tool tool = activeTool(Map.of());
        IllegalStateException error = new IllegalStateException("broken");
        runReturns(Outcome.FAILED, Map.of(), error);

        ToolException e = assertThrows(ToolException.class, () -> tool.call(Map.of(), MODEL_CONTEXT));

        assertFalse(e instanceof ToolDeclinedException);
        assertFalse(e.isUnrecoverable());
        assertSame(error, e.getCause());
        assertEquals("Rule 'Play radio' failed. Some of its actions may already have run, so do not simply repeat the "
                + "call.", e.getMessage());
    }

    @Test
    public void failsWhenTheRuleIsStoppedDuringTheRun() {
        Tool tool = activeTool(Map.of());
        when(callback.runAsyncWithResult(any(), anyBoolean(), any())).thenAnswer(invocation -> {
            toolCall(invocation.getArgument(2)).reply("Playing jazz");
            return completed(Outcome.STOPPED, Map.of(), null);
        });

        ToolException e = assertThrows(ToolException.class, () -> tool.call(Map.of(), MODEL_CONTEXT));

        assertFalse(e instanceof ToolDeclinedException);
        assertEquals("Rule 'Play radio' was stopped before it finished. Some of its actions may already have run, so "
                + "do not simply repeat the call.", e.getMessage());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void cancelsTheRunWhenInterrupted() throws Exception {
        Tool tool = activeTool(Map.of());
        Future<RuleRunResult> run = mock(Future.class);
        when(run.get()).thenThrow(new InterruptedException());
        when(callback.runAsyncWithResult(any(), anyBoolean(), any())).thenReturn(run);

        try {
            assertThrows(ToolException.class, () -> tool.call(Map.of(), MODEL_CONTEXT));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        verify(run).cancel(false);
    }

    private ToolCallTriggerHandler createHandler(Map<String, Object> config) {
        return new ToolCallTriggerHandler(
                ModuleBuilder.createTrigger().withId(TRIGGER_ID).withTypeUID(ToolCallTriggerHandler.MODULE_TYPE_ID)
                        .withConfiguration(new Configuration(new HashMap<>(config))).build(),
                RULE_UID, provider);
    }

    private Tool createTool(Map<String, Object> config) {
        return createHandler(config).createTool(RULE);
    }

    private Tool activeTool(Map<String, Object> config) {
        ToolCallTriggerHandler handler = createHandler(config);
        handler.setCallback(callback);
        return handler.createTool(RULE);
    }

    private void runReturns(Outcome outcome, Map<String, @Nullable Object> context, @Nullable Throwable error) {
        when(callback.runAsyncWithResult(any(), anyBoolean(), any())).thenReturn(completed(outcome, context, error));
    }

    private static CompletableFuture<RuleRunResult> completed(Outcome outcome, Map<String, @Nullable Object> context,
            @Nullable Throwable error) {
        return CompletableFuture.completedFuture(new RuleRunResult(outcome, context, error));
    }

    @SuppressWarnings("unchecked")
    private Map<String, @Nullable Object> runOutputs() {
        ArgumentCaptor<Map<String, @Nullable Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(callback).runAsyncWithResult(eq(RULE_UID), eq(true), captor.capture());
        return captor.getValue();
    }

    private static RuleToolCall toolCall(Map<String, @Nullable Object> outputs) {
        return (RuleToolCall) Objects.requireNonNull(outputs.get("tool.toolCall"));
    }
}
