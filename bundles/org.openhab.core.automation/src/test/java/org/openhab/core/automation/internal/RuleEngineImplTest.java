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
package org.openhab.core.automation.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleRunResult;
import org.openhab.core.automation.RuleRunResult.Outcome;
import org.openhab.core.automation.handler.ActionHandler;
import org.openhab.core.automation.handler.ConditionHandler;
import org.openhab.core.automation.handler.ModuleHandlerFactory;
import org.openhab.core.automation.type.ActionType;
import org.openhab.core.automation.type.ConditionType;
import org.openhab.core.automation.type.ModuleTypeRegistry;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.service.ReadyMarker;
import org.openhab.core.service.ReadyService;
import org.openhab.core.service.StartLevelService;
import org.openhab.core.storage.Storage;
import org.openhab.core.storage.StorageService;

/**
 * Tests for {@link RuleEngineImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class RuleEngineImplTest {

    private static final String ACTION_TYPE = "test.Action";
    private static final String CONDITION_TYPE = "test.Condition";
    private static final String RULE_UID = "rule";

    private @Mock @NonNullByDefault({}) ModuleTypeRegistry moduleTypeRegistry;
    private @Mock @NonNullByDefault({}) RuleRegistry ruleRegistry;
    private @Mock @NonNullByDefault({}) StorageService storageService;
    private @Mock @NonNullByDefault({}) Storage<Object> storage;
    private @Mock @NonNullByDefault({}) ReadyService readyService;
    private @Mock @NonNullByDefault({}) StartLevelService startLevelService;
    private @Mock @NonNullByDefault({}) ModuleHandlerFactory factory;
    private @Mock @NonNullByDefault({}) ActionHandler actionHandler;
    private @Mock @NonNullByDefault({}) ConditionHandler conditionHandler;

    private @NonNullByDefault({}) RuleEngineImpl engine;

    @BeforeEach
    public void setUp() {
        when(storageService.getStorage(any(), any())).thenReturn(storage);
        when(moduleTypeRegistry.get(ACTION_TYPE)).thenReturn(new ActionType(ACTION_TYPE, null, null));
        when(moduleTypeRegistry.get(CONDITION_TYPE)).thenReturn(new ConditionType(CONDITION_TYPE, null, null));
        when(factory.getTypes()).thenReturn(List.of(ACTION_TYPE, CONDITION_TYPE));
        when(factory.getHandler(any(), any())).thenAnswer(
                invocation -> invocation.getArgument(0) instanceof Action ? actionHandler : conditionHandler);
        when(ruleRegistry.stream()).thenAnswer(invocation -> Stream.of());

        engine = new RuleEngineImpl(Map.of("disabledRules.cleanupDelayMinutes", 0), moduleTypeRegistry, ruleRegistry,
                storageService, readyService, startLevelService);
        engine.addModuleHandlerFactory(factory);
        engine.onReadyMarkerAdded(new ReadyMarker("", ""));
        verify(readyService, timeout(10000)).markReady(any());
    }

    @AfterEach
    public void tearDown() {
        engine.deactivate();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void reportsStoppedWhenDisabledDuringTheConditions(boolean satisfied) throws Exception {
        CountDownLatch checking = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(conditionHandler.isSatisfied(any())).thenAnswer(invocation -> {
            checking.countDown();
            // Disabling the rule interrupts this thread
            while (release.getCount() > 0) {
                Thread.onSpinWait();
            }
            return satisfied;
        });
        engine.addRule(rule());

        Future<RuleRunResult> run = engine.runAsyncWithResult(RULE_UID, true, null);
        assertTrue(checking.await(10, TimeUnit.SECONDS));
        engine.setEnabled(RULE_UID, false);
        release.countDown();

        assertEquals(Outcome.STOPPED, run.get(10, TimeUnit.SECONDS).outcome());
        verify(actionHandler, never()).execute(any());
    }

    @Test
    public void reportsConditionsNotMet() throws Exception {
        engine.addRule(rule());

        RuleRunResult result = engine.runAsyncWithResult(RULE_UID, true, null).get(10, TimeUnit.SECONDS);

        assertEquals(Outcome.CONDITIONS_NOT_MET, result.outcome());
    }

    @Test
    public void reportsNotRunWhenRemovedAfterTheRunLeftTheQueue() throws Exception {
        engine.addRule(rule());

        Future<RuleRunResult> run;
        synchronized (engine) {
            run = engine.runAsyncWithResult(RULE_UID, true, null);
            while (!isRunWaitingForTheEngine()) {
                Thread.onSpinWait();
            }
            engine.removeRule(RULE_UID);
        }

        assertEquals(Outcome.NOT_RUN, run.get(10, TimeUnit.SECONDS).outcome());
    }

    private static boolean isRunWaitingForTheEngine() {
        return Thread.getAllStackTraces().entrySet().stream()
                .anyMatch(thread -> thread.getKey().getState() == Thread.State.BLOCKED && Stream.of(thread.getValue())
                        .anyMatch(frame -> frame.getClassName().endsWith("RunRuleCallable")));
    }

    private static Rule rule() {
        return RuleBuilder.create(RULE_UID)
                .withConditions(ModuleBuilder.createCondition().withId("first").withTypeUID(CONDITION_TYPE).build(),
                        ModuleBuilder.createCondition().withId("second").withTypeUID(CONDITION_TYPE).build())
                .withActions(ModuleBuilder.createAction().withId("action").withTypeUID(ACTION_TYPE).build()).build();
    }
}
