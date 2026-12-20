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
import static org.hamcrest.Matchers.is;

import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.core.auth.Role;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolPermissions.Decision;
import org.openhab.core.tool.ToolSource;

/**
 * Tests for {@link ToolPermissionsImpl}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolPermissionsImplTest {

    private final ToolPermissionsImpl permissions = new ToolPermissionsImpl();

    @Test
    public void adminOnlyToolIsDeniedToUsers() {
        TestTool tool = new TestTool("admin", ToolEffect.READ, true, Set.of());

        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MCP, null)), is(Decision.DENY));
        assertThat(permissions.check(tool, new ToolCaller(ToolSource.MCP, "admin", Set.of(Role.ADMIN), null)),
                is(Decision.ALLOW));
    }

    @Test
    public void riskyToolNeedsConfirmationFromModelsAndSentences() {
        TestTool tool = new TestTool("unlock", ToolEffect.RISKY, false, Set.of());

        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MODEL, null)), is(Decision.CONFIRM));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.SENTENCE, null)), is(Decision.CONFIRM));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MCP, null)), is(Decision.ALLOW));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.RULE, null)), is(Decision.ALLOW));
    }

    @Test
    public void changeToolIsAllowed() {
        assertThat(permissions.check(new TestTool("light"), ToolCaller.anonymous(ToolSource.MODEL, null)),
                is(Decision.ALLOW));
    }
}
