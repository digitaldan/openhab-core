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
package org.openhab.core.automation.module.script.internal.handler;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

import javax.script.ScriptContext;
import javax.script.ScriptEngine;
import javax.script.ScriptException;
import javax.script.SimpleScriptContext;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.handler.ActionFailedException;
import org.openhab.core.automation.module.script.LockableScriptEngine;
import org.openhab.core.automation.module.script.ScriptEngineContainer;
import org.openhab.core.automation.module.script.ScriptEngineManager;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.config.core.Configuration;

/**
 * Tests the {@link ScriptActionHandler}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class ScriptActionHandlerTest {

    private static final String SCRIPT = "the script";

    private @Mock @NonNullByDefault({}) ScriptEngineManager scriptEngineManager;
    private @Mock @NonNullByDefault({}) ScriptEngineContainer scriptEngineContainer;
    private @Mock @NonNullByDefault({}) ScriptEngine scriptEngine;
    private final ScriptContext scriptContext = new SimpleScriptContext();

    private @NonNullByDefault({}) ScriptActionHandler handler;

    @BeforeEach
    public void setUp() {
        when(scriptEngineManager.createScriptEngine(eq("test"), any())).thenReturn(scriptEngineContainer);
        when(scriptEngineContainer.getScriptEngine()).thenReturn(scriptEngine);
        when(scriptEngine.getContext()).thenReturn(scriptContext);

        Action action = ModuleBuilder.createAction().withId("action").withTypeUID(ScriptActionHandler.TYPE_ID)
                .withConfiguration(new Configuration(Map.of("type", "test", "script", SCRIPT))).build();
        handler = new ScriptActionHandler(action, "rule", scriptEngineManager, removed -> {
        });
    }

    @Test
    public void returnsTheScriptResult() throws ScriptException {
        when(scriptEngine.eval(SCRIPT)).thenReturn("done");

        Map<String, @Nullable Object> outputs = Objects.requireNonNull(handler.execute(Map.of("input", "value")));

        assertThat(outputs.get("result"), is("done"));
        assertThat(scriptContext.getAttribute("input"), is(nullValue()));
    }

    @Test
    public void reportsScriptErrorsToTheRuleEngine() throws ScriptException {
        ScriptException error = new ScriptException("Script failed");
        when(scriptEngine.eval(SCRIPT)).thenThrow(error);

        ActionFailedException thrown = assertThrows(ActionFailedException.class,
                () -> handler.execute(Map.of("input", "value")));

        assertThat(thrown.getCause(), is(error));
        assertThat(scriptContext.getAttribute("input"), is(nullValue()));
    }

    @Test
    public void reportsAScriptThatCanNotGetItsLock() throws Exception {
        LockableScriptEngine lockableEngine = mock(LockableScriptEngine.class);
        Lock lock = mock(Lock.class);
        when(lockableEngine.getContext()).thenReturn(scriptContext);
        when(lockableEngine.getLock()).thenReturn(lock);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(false);
        when(scriptEngineContainer.getScriptEngine()).thenReturn(lockableEngine);

        assertThrows(ActionFailedException.class, () -> handler.execute(Map.of()));
    }

    @Test
    public void reportsAMissingScriptEngine() {
        when(scriptEngineManager.createScriptEngine(eq("test"), any())).thenReturn(null);

        assertThrows(ActionFailedException.class, () -> handler.execute(Map.of()));
    }
}
