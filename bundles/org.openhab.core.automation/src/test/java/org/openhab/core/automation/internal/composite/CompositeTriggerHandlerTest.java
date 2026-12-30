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
package org.openhab.core.automation.internal.composite;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.openhab.core.automation.RuleRunResult;
import org.openhab.core.automation.RuleRunResult.Outcome;
import org.openhab.core.automation.Trigger;
import org.openhab.core.automation.handler.TriggerHandler;
import org.openhab.core.automation.handler.TriggerHandlerCallback;
import org.openhab.core.automation.type.CompositeTriggerType;
import org.openhab.core.automation.util.ModuleBuilder;

/**
 * Tests for {@link CompositeTriggerHandler}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class CompositeTriggerHandlerTest {

    @Test
    public void passesRunAsyncWithResultOn() {
        Trigger trigger = ModuleBuilder.createTrigger().withId("trigger").withTypeUID("test.composite").build();
        CompositeTriggerHandler handler = new CompositeTriggerHandler(trigger,
                new CompositeTriggerType("test.composite", null, null, List.of()),
                new LinkedHashMap<Trigger, @Nullable TriggerHandler>(), "rule");
        TriggerHandlerCallback callback = mock(TriggerHandlerCallback.class);
        Future<RuleRunResult> run = CompletableFuture
                .completedFuture(new RuleRunResult(Outcome.COMPLETED, Map.of(), null));
        when(callback.runAsyncWithResult("rule", true, Map.of())).thenReturn(run);
        handler.setCallback(callback);

        assertSame(run, handler.runAsyncWithResult("rule", true, Map.of()));
    }
}
