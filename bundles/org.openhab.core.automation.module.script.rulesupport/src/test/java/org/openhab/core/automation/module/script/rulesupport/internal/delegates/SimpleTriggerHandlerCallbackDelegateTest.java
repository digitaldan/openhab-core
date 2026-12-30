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
package org.openhab.core.automation.module.script.rulesupport.internal.delegates;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.core.automation.RuleRunResult;
import org.openhab.core.automation.RuleRunResult.Outcome;
import org.openhab.core.automation.handler.TriggerHandlerCallback;
import org.openhab.core.automation.util.ModuleBuilder;

/**
 * Tests for {@link SimpleTriggerHandlerCallbackDelegate}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class SimpleTriggerHandlerCallbackDelegateTest {

    @Test
    public void passesRunAsyncWithResultOn() {
        TriggerHandlerCallback callback = mock(TriggerHandlerCallback.class);
        Future<RuleRunResult> run = CompletableFuture
                .completedFuture(new RuleRunResult(Outcome.COMPLETED, Map.of(), null));
        when(callback.runAsyncWithResult("rule", true, Map.of())).thenReturn(run);
        SimpleTriggerHandlerCallbackDelegate delegate = new SimpleTriggerHandlerCallbackDelegate(
                ModuleBuilder.createTrigger().withId("trigger").withTypeUID("test.trigger").build(), callback);

        assertSame(run, delegate.runAsyncWithResult("rule", true, Map.of()));
    }
}
