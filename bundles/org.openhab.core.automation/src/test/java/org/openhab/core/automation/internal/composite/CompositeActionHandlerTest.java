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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.handler.ActionFailedException;
import org.openhab.core.automation.handler.ActionHandler;
import org.openhab.core.automation.type.CompositeActionType;
import org.openhab.core.automation.util.ModuleBuilder;

/**
 * Tests for {@link CompositeActionHandler}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class CompositeActionHandlerTest {

    @Test
    public void runsTheOtherChildrenAfterAHandledFailure() {
        Action first = ModuleBuilder.createAction().withId("first").withTypeUID("test.child").build();
        Action second = ModuleBuilder.createAction().withId("second").withTypeUID("test.child").build();
        ActionHandler failing = mock(ActionHandler.class);
        ActionFailedException failure = new ActionFailedException("failed");
        when(failing.execute(any())).thenThrow(failure);
        ActionHandler working = mock(ActionHandler.class);
        LinkedHashMap<Action, @Nullable ActionHandler> handlers = new LinkedHashMap<>();
        handlers.put(first, failing);
        handlers.put(second, working);
        CompositeActionHandler handler = new CompositeActionHandler(
                ModuleBuilder.createAction().withId("composite").withTypeUID("test.composite").build(),
                new CompositeActionType("test.composite", null, null, null, List.of(first, second)), handlers, "rule");

        assertSame(failure, assertThrows(ActionFailedException.class, () -> handler.execute(Map.of())));
        verify(working).execute(any());
    }
}
