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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.common.ThreadPoolManager;

/**
 * Tests for {@link TriggerHandlerCallbackImpl}. Each test runs once with a thread per rule and once with the shared
 * rules thread pool.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class TriggerHandlerCallbackImplTest {

    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private @NonNullByDefault({}) TriggerHandlerCallbackImpl callback;

    @AfterEach
    public void tearDown() {
        release.countDown();
        callback.dispose();
        RulesPool.setSize("0");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    public void aQueuedRunIsDroppedWhenTheRuleStops(boolean sharedPool) throws Exception {
        createCallback(sharedPool);
        CompletableFuture<String> running = new CompletableFuture<>();
        callback.submitRun(running, this::block, () -> running.complete("dropped"));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        CompletableFuture<String> queued = new CompletableFuture<>();
        callback.submitRun(queued, () -> "ran", () -> queued.complete("dropped"));

        callback.dispose();
        release.countDown();

        assertThat(queued.get(5, TimeUnit.SECONDS), is("dropped"));
        assertThat(running.get(5, TimeUnit.SECONDS), is("ran"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    public void aRunCancelledBeforeItStartsIsSkipped(boolean sharedPool) throws Exception {
        createCallback(sharedPool);
        callback.submitRun(new CompletableFuture<>(), this::block, () -> {
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        AtomicBoolean skippedRan = new AtomicBoolean();
        CompletableFuture<String> skipped = new CompletableFuture<>();
        callback.submitRun(skipped, () -> {
            skippedRan.set(true);
            return "ran";
        }, () -> {
        });
        CompletableFuture<String> next = new CompletableFuture<>();
        callback.submitRun(next, () -> "ran", () -> {
        });

        skipped.cancel(false);
        release.countDown();

        assertThat(next.get(5, TimeUnit.SECONDS), is("ran"));
        assertThat(skippedRan.get(), is(false));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    public void cancellingARunningRunKeepsTheNextOneWaiting(boolean sharedPool) throws Exception {
        createCallback(sharedPool);
        AtomicBoolean firstEnded = new AtomicBoolean();
        CompletableFuture<String> running = new CompletableFuture<>();
        callback.submitRun(running, () -> {
            String result = block();
            firstEnded.set(true);
            return result;
        }, () -> {
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));

        running.cancel(false);
        CompletableFuture<Boolean> next = new CompletableFuture<>();
        callback.submitRun(next, firstEnded::get, () -> {
        });
        release.countDown();

        assertThat(next.get(5, TimeUnit.SECONDS), is(true));
    }

    private String block() {
        started.countDown();
        try {
            release.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "ran";
    }

    private void createCallback(boolean sharedPool) {
        RulesPool.setSize(sharedPool ? "5" : "0");
        callback = new TriggerHandlerCallbackImpl(mock(RuleEngineImpl.class), "rule");
    }

    /**
     * Sets the size of the shared rules thread pool. With a size of 0 each rule gets its own thread.
     */
    private static class RulesPool extends ThreadPoolManager {
        static void setSize(String size) {
            new RulesPool().modified(Map.of("rules", size));
        }
    }
}
