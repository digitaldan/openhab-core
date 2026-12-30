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
package org.openhab.core.tool.internal;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.openhab.core.auth.Role;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolDeclinedException;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolExecutor.Outcome;
import org.openhab.core.tool.ToolExecutor.Outcome.Status;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.ToolProvider;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.tool.UnrecoverableToolException;

/**
 * Tests for {@link ToolExecutorImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Timeout(10)
public class ToolExecutorImplTest {

    private static final ToolContext USER = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);

    private final ToolServiceProvider provider = new ToolServiceProvider();
    private final TestRegistry registry = new TestRegistry();
    private final ToolExecutorImpl executor = new ToolExecutorImpl(registry,
            new ToolPermissionsImpl(new AnonymousAccess(Map.of()),
                    new TestGroupRegistry(Map.of(), new TestGroup(ToolGroupRegistry.GENERAL, ToolAccess.EVERYONE),
                            new TestGroup("scripts", ToolAccess.ADMINISTRATORS))),
            Duration.ofMillis(500));

    private @Nullable Map<String, Object> received;

    @BeforeEach
    public void setUp() {
        registry.add(provider);
    }

    @Test
    public void unknownToolIsNotFound() {
        assertThat(call("missing", Map.of()).status(), is(Status.NOT_FOUND));
    }

    @Test
    public void toolForAdministratorsIsNotFoundForUsers() {
        add(new CallTool("admin", List.of(), ToolEffect.READ, "scripts", inputs -> "done"));

        assertThat(call("admin", Map.of()), is(new Outcome(Status.NOT_FOUND, "There is no tool 'admin'.")));

        ToolContext admin = ToolContext.of(new ToolCaller(ToolSource.MODEL, "admin", Set.of(Role.ADMIN), null),
                Locale.ENGLISH);
        assertThat(executor.call("admin", Map.of(), admin, false).status(), is(Status.DONE));
    }

    @Test
    public void riskyToolNeedsConfirmation() {
        add(new CallTool("unlock", List.of(), ToolEffect.RISKY, ToolGroupRegistry.GENERAL, inputs -> "unlocked"));

        assertThat(call("unlock", Map.of()), is(new Outcome(Status.NEEDS_CONFIRMATION, "unlock")));
        assertThat(executor.call("unlock", Map.of(), USER, true), is(new Outcome(Status.DONE, "unlocked")));
    }

    @Test
    public void inputsAreCheckedBeforeAskingForConfirmation() {
        add(new CallTool("unlock", List.of(new ToolInput("door", ToolInputType.STRING, "", true)), ToolEffect.RISKY,
                ToolGroupRegistry.GENERAL, inputs -> "unlocked"));

        assertThat(call("unlock", Map.of()), is(new Outcome(Status.INVALID_INPUT, "Missing required input 'door'.")));
    }

    @Test
    public void objectWithoutFieldsAcceptsAnyKeys() {
        add(recording(List.of(ToolInput.object("values", "", List.of(), true))));

        assertThat(call("record", Map.of("values", Map.of("a", 1, "b", "x"))).status(), is(Status.DONE));
        assertThat(received, is(Map.of("values", Map.of("a", 1, "b", "x"))));
    }

    @Test
    public void inputsAreConvertedToTheirTypes() {
        ToolInput room = new ToolInput("room", ToolInputType.STRING, "", true);
        ToolInput place = ToolInput.object("place", "", List.of(room), false);
        add(recording(List.of(new ToolInput("level", ToolInputType.NUMBER, "", true),
                new ToolInput("count", ToolInputType.INTEGER, "", true),
                new ToolInput("on", ToolInputType.BOOLEAN, "", true),
                ToolInput.choice("mode", "", List.of("HEAT", "COOL"), true),
                ToolInput.list("ids", "", new ToolInput("item", ToolInputType.INTEGER, "", true), true), place)));

        Map<String, @Nullable Object> inputs = new HashMap<>();
        inputs.put("level", "21.5");
        inputs.put("count", 3.0);
        inputs.put("on", "TRUE");
        inputs.put("mode", "heat");
        inputs.put("ids", List.of("1", 2));
        inputs.put("place", Map.of("room", "kitchen"));

        assertThat(call("record", inputs).status(), is(Status.DONE));
        assertThat(received, is(Map.of("level", new BigDecimal("21.5"), "count", 3L, "on", true, "mode", "HEAT", "ids",
                List.of(1L, 2L), "place", Map.of("room", "kitchen"))));
    }

    @Test
    public void optionalNullInputIsLeftOut() {
        add(recording(List.of(new ToolInput("limit", ToolInputType.INTEGER, "", false))));

        Map<String, @Nullable Object> inputs = new HashMap<>();
        inputs.put("limit", null);

        assertThat(call("record", inputs).status(), is(Status.DONE));
        assertThat(received, is(Map.of()));
    }

    @Test
    public void invalidInputsAreRejected() {
        add(recording(List.of(new ToolInput("count", ToolInputType.INTEGER, "", true),
                ToolInput.choice("mode", "", List.of("HEAT", "COOL"), false),
                ToolInput.object("place", "", List.of(new ToolInput("room", ToolInputType.STRING, "", true)), false))));

        assertInvalid(Map.of(), "Missing required input 'count'.");
        assertInvalid(Map.of("count", 1, "other", 2), "Unknown input 'other'.");
        assertInvalid(Map.of("count", "many"), "Input 'count' must be a number.");
        assertInvalid(Map.of("count", 1.5), "Input 'count' must be a whole number.");
        assertInvalid(Map.of("count", 1, "mode", "FAN"), "Input 'mode' must be one of: HEAT, COOL.");
        assertInvalid(Map.of("count", 1, "place", Map.of()), "Missing required input 'place.room'.");
        assertThat(received, is(nullValue()));
    }

    @Test
    public void toolExceptionsSetTheStatus() {
        add(new CallTool("declined", List.of(), ToolEffect.READ, ToolGroupRegistry.GENERAL, inputs -> {
            throw new ToolDeclinedException("not mine");
        }));
        add(new CallTool("stopped", List.of(), ToolEffect.READ, ToolGroupRegistry.GENERAL, inputs -> {
            throw new UnrecoverableToolException("read-only");
        }));
        add(new CallTool("failed", List.of(), ToolEffect.READ, ToolGroupRegistry.GENERAL, inputs -> {
            throw new ToolException("try again");
        }));
        add(new CallTool("broken", List.of(), ToolEffect.READ, ToolGroupRegistry.GENERAL, inputs -> {
            throw new IllegalStateException("bug");
        }));

        assertThat(call("declined", Map.of()), is(new Outcome(Status.DECLINED, "not mine")));
        assertThat(call("stopped", Map.of()), is(new Outcome(Status.STOPPED, "read-only")));
        assertThat(call("failed", Map.of()), is(new Outcome(Status.FAILED, "try again")));
        assertThat(call("broken", Map.of()), is(new Outcome(Status.FAILED, "The tool 'broken' failed.")));
    }

    @Test
    public void slowToolTimesOutAndIsInterrupted() throws InterruptedException {
        CountDownLatch interrupted = new CountDownLatch(1);
        add(new CallTool("slow", List.of(), ToolEffect.READ, ToolGroupRegistry.GENERAL, inputs -> {
            try {
                Thread.sleep(Duration.ofMinutes(1));
            } catch (InterruptedException e) {
                interrupted.countDown();
            }
            return "late";
        }));

        assertThat(call("slow", Map.of()).status(), is(Status.TIMED_OUT));
        assertThat(interrupted.await(5, TimeUnit.SECONDS), is(true));
    }

    @Test
    public void timeoutOfTheToolReplacesTheDefault() {
        add(new CallTool("slow", List.of(), ToolEffect.READ, ToolGroupRegistry.GENERAL, inputs -> {
            try {
                Thread.sleep(Duration.ofSeconds(1));
            } catch (InterruptedException e) {
                return "interrupted";
            }
            return "done";
        }, Duration.ofSeconds(8)));

        assertThat(call("slow", Map.of()), is(new Outcome(Status.DONE, "done")));
    }

    @Test
    public void failingToolMetadataIsReturnedAsFailure() {
        Tool broken = mock(Tool.class);
        when(broken.getUID()).thenReturn("broken");
        when(broken.getGroup()).thenReturn(ToolGroupRegistry.GENERAL);
        when(broken.getEffect()).thenReturn(ToolEffect.READ);
        when(broken.getInputs(any())).thenThrow(new IllegalStateException("bug"));
        add(broken);

        assertThat(call("broken", Map.of()), is(new Outcome(Status.FAILED, "The tool 'broken' failed.")));
    }

    private Outcome call(String uid, Map<String, @Nullable Object> inputs) {
        return executor.call(uid, inputs, USER, false);
    }

    private void assertInvalid(Map<String, @Nullable Object> inputs, String message) {
        assertThat(call("record", inputs), is(new Outcome(Status.INVALID_INPUT, message)));
    }

    private Tool recording(List<ToolInput> inputs) {
        return new CallTool("record", inputs, ToolEffect.CHANGE, ToolGroupRegistry.GENERAL, values -> {
            received = values;
            return "ok";
        });
    }

    private interface Call {
        String call(Map<String, Object> inputs) throws ToolException;
    }

    private void add(Tool tool) {
        provider.addTool(tool, Map.of());
    }

    private record CallTool(String uid, List<ToolInput> inputs, ToolEffect effect, String group, Call action,
            @Nullable Duration timeout) implements Tool {

        CallTool(String uid, List<ToolInput> inputs, ToolEffect effect, String group, Call action) {
            this(uid, inputs, effect, group, action, null);
        }

        @Override
        public @Nullable Duration getTimeout() {
            return timeout;
        }

        @Override
        public String getUID() {
            return uid;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return uid;
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return uid;
        }

        @Override
        public List<ToolInput> getInputs(@Nullable Locale locale) {
            return inputs;
        }

        @Override
        public ToolEffect getEffect() {
            return effect;
        }

        @Override
        public @Nullable String getGroup() {
            return group;
        }

        @Override
        public String call(Map<String, Object> inputs, ToolContext context) throws ToolException {
            return action.call(inputs);
        }
    }

    private static class TestRegistry extends ToolRegistryImpl {

        TestRegistry() {
            super(new ToolPermissionsImpl(new AnonymousAccess(Map.of()),
                    new TestGroupRegistry(Map.of(), new TestGroup(ToolGroupRegistry.GENERAL, ToolAccess.EVERYONE),
                            new TestGroup("scripts", ToolAccess.ADMINISTRATORS))));
        }

        void add(ToolProvider toolProvider) {
            addProvider(toolProvider);
        }
    }
}
