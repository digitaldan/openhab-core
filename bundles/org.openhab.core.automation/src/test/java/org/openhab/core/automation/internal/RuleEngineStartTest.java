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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.handler.ActionHandler;
import org.openhab.core.automation.handler.ModuleHandlerFactory;
import org.openhab.core.automation.handler.TriggerHandler;
import org.openhab.core.automation.internal.module.handler.SystemTriggerHandler;
import org.openhab.core.automation.type.ActionType;
import org.openhab.core.automation.type.ModuleTypeRegistry;
import org.openhab.core.automation.type.TriggerType;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.common.ThreadPoolManager;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.service.ReadyMarker;
import org.openhab.core.service.ReadyService;
import org.openhab.core.service.StartLevelService;
import org.openhab.core.storage.Storage;
import org.openhab.core.storage.StorageService;

/**
 * Tests the start of the {@link RuleEngineImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@ExtendWith(MockitoExtension.class)
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class RuleEngineStartTest {

    private static final String ACTION_TYPE = "test.Action";
    private static final String RULE_UID = "rule";

    private @Mock @NonNullByDefault({}) ModuleTypeRegistry moduleTypeRegistry;
    private @Mock @NonNullByDefault({}) RuleRegistry ruleRegistry;
    private @Mock @NonNullByDefault({}) StorageService storageService;
    private @Mock @NonNullByDefault({}) Storage<Object> storage;
    private @Mock @NonNullByDefault({}) ReadyService readyService;
    private @Mock @NonNullByDefault({}) StartLevelService startLevelService;
    private @Mock @NonNullByDefault({}) ModuleHandlerFactory factory;
    private @Mock @NonNullByDefault({}) ActionHandler actionHandler;
    private @Mock @NonNullByDefault({}) TriggerHandler triggerHandler;

    /**
     * @param poolSize the size of the shared pool of the rules, or 0 for a thread per rule
     */
    @ParameterizedTest
    @ValueSource(strings = { "0", "2" })
    public void startsAndReturnsWhenQueuedRunsAreDropped(String poolSize) throws Exception {
        setRulesThreadPoolSize(poolSize);
        Rule rule = RuleBuilder.create(RULE_UID).withTriggers(ModuleBuilder.createTrigger().withId("trigger")
                .withTypeUID(SystemTriggerHandler.STARTLEVEL_MODULE_TYPE_ID)
                .withConfiguration(
                        new Configuration(Map.of(SystemTriggerHandler.CFG_STARTLEVEL, BigDecimal.valueOf(40))))
                .build()).withActions(ModuleBuilder.createAction().withId("action").withTypeUID(ACTION_TYPE).build())
                .build();
        when(storageService.getStorage(any(), any())).thenReturn(storage);
        when(moduleTypeRegistry.get(ACTION_TYPE)).thenReturn(new ActionType(ACTION_TYPE, null, null));
        when(moduleTypeRegistry.get(SystemTriggerHandler.STARTLEVEL_MODULE_TYPE_ID))
                .thenReturn(new TriggerType(SystemTriggerHandler.STARTLEVEL_MODULE_TYPE_ID, null, null));
        when(factory.getTypes()).thenReturn(List.of(ACTION_TYPE, SystemTriggerHandler.STARTLEVEL_MODULE_TYPE_ID));
        when(factory.getHandler(any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0) instanceof Action ? actionHandler : triggerHandler);
        when(ruleRegistry.stream()).thenAnswer(invocation -> Stream.of(rule));
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(actionHandler.execute(any())).thenAnswer(invocation -> {
            running.countDown();
            // Disabling the rule interrupts this thread
            while (release.getCount() > 0) {
                Thread.onSpinWait();
            }
            return null;
        });
        RuleEngineImpl engine = new RuleEngineImpl(Map.of("disabledRules.cleanupDelayMinutes", 0), moduleTypeRegistry,
                ruleRegistry, storageService, readyService, startLevelService);
        try {
            engine.addModuleHandlerFactory(factory);
            engine.addRule(rule);

            engine.runAsync(RULE_UID);
            assertTrue(running.await(10, TimeUnit.SECONDS));
            engine.onReadyMarkerAdded(new ReadyMarker("", ""));
            while (!isWaitingForTheRun("OH-ruleengine")) {
                Thread.onSpinWait();
            }
            CompletableFuture<Map<String, @Nullable Object>> runNow = new CompletableFuture<>();
            Thread caller = new Thread(() -> {
                try {
                    runNow.complete(engine.runNow(RULE_UID));
                } catch (RuntimeException e) {
                    runNow.completeExceptionally(e);
                }
            }, "runNow");
            caller.setDaemon(true);
            caller.start();
            while (!isWaitingForTheRun("runNow")) {
                Thread.onSpinWait();
            }
            engine.setEnabled(RULE_UID, false);

            assertEquals(Map.of(), runNow.get(10, TimeUnit.SECONDS));
            verify(readyService, timeout(10000)).markReady(any());
            assertTrue(engine.isStarted());
        } finally {
            release.countDown();
            engine.deactivate();
            setRulesThreadPoolSize("0");
        }
    }

    @Test
    public void initializesARuleWhoseHandlerIsAddedDuringTheLookup() {
        String lateType = "test.LateAction";
        Rule rule = RuleBuilder.create(RULE_UID)
                .withActions(ModuleBuilder.createAction().withId("late").withTypeUID(lateType).build(),
                        ModuleBuilder.createAction().withId("action").withTypeUID(ACTION_TYPE).build())
                .build();
        when(storageService.getStorage(any(), any())).thenReturn(storage);
        when(moduleTypeRegistry.get(ACTION_TYPE)).thenReturn(new ActionType(ACTION_TYPE, null, null));
        when(moduleTypeRegistry.get(lateType)).thenReturn(new ActionType(lateType, null, null));
        RuleEngineImpl engine = new RuleEngineImpl(Map.of("disabledRules.cleanupDelayMinutes", 0), moduleTypeRegistry,
                ruleRegistry, storageService, readyService, startLevelService);
        ModuleHandlerFactory lateFactory = mock(ModuleHandlerFactory.class);
        when(lateFactory.getTypes()).thenReturn(List.of(lateType));
        when(lateFactory.getHandler(any(), any())).thenReturn(actionHandler);
        when(factory.getTypes()).thenReturn(List.of(ACTION_TYPE));
        when(factory.getHandler(any(), any())).thenAnswer(invocation -> {
            // The handler of the first action was already looked up
            engine.addModuleHandlerFactory(lateFactory);
            return actionHandler;
        }).thenReturn(actionHandler);
        try {
            engine.addModuleHandlerFactory(factory);
            engine.addRule(rule);

            assertEquals(RuleStatus.IDLE, engine.getStatus(RULE_UID));
        } finally {
            engine.deactivate();
        }
    }

    private static boolean isWaitingForTheRun(String threadName) {
        return Thread.getAllStackTraces().entrySet().stream()
                .filter(thread -> thread.getKey().getName().startsWith(threadName))
                .flatMap(thread -> Stream.of(thread.getValue())).anyMatch(frame -> "get".equals(frame.getMethodName())
                        && frame.getClassName().matches("java.util.concurrent.(FutureTask|CompletableFuture)"));
    }

    private static void setRulesThreadPoolSize(String size) {
        new ThreadPoolManager() {
            void apply() {
                modified(Map.of("rules", size));
            }
        }.apply();
    }
}
