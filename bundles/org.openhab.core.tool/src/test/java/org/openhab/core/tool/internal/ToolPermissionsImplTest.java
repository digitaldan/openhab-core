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

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.core.auth.Role;
import org.openhab.core.tool.ToolAccess;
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

    private static final ToolCaller ANONYMOUS = ToolCaller.anonymous(ToolSource.MODEL, null);
    private static final ToolCaller USER = new ToolCaller(ToolSource.MODEL, "user", Set.of(Role.USER), null);
    private static final ToolCaller ADMIN = new ToolCaller(ToolSource.MODEL, "admin", Set.of(Role.ADMIN), null);
    private static final ToolCaller DELETED_USER = new ToolCaller(ToolSource.MODEL, "gone", Set.of(), null);

    private static final TestTool LIMITED_TOOL = new TestTool("light");
    private static final TestTool FULL_TOOL = new TestTool("script", ToolEffect.READ, ToolAccess.FULL, Set.of());

    private final AnonymousAccess anonymousAccess = new AnonymousAccess(Map.of());
    private final ToolPermissionsImpl permissions = new ToolPermissionsImpl(anonymousAccess, Map.of());

    @Test
    public void nobodyHasFullAccessByDefault() {
        for (ToolCaller caller : List.of(ANONYMOUS, USER, ADMIN)) {
            assertThat(permissions.hasAccess(caller), is(true));
            assertThat(permissions.hasFullAccess(caller), is(false));
            assertThat(permissions.check(LIMITED_TOOL, caller), is(Decision.ALLOW));
            assertThat(permissions.check(FULL_TOOL, caller), is(Decision.DENY));
        }
    }

    @Test
    public void onlyAdministratorsGetFullAccess() {
        permissions.modified(Map.of("fullAccess", true));

        assertThat(permissions.check(FULL_TOOL, ADMIN), is(Decision.ALLOW));
        assertThat(permissions.check(FULL_TOOL, USER), is(Decision.DENY));
        assertThat(permissions.check(FULL_TOOL, ANONYMOUS), is(Decision.DENY));

        permissions.modified(Map.of("fullAccess", false));
        assertThat(permissions.check(FULL_TOOL, ADMIN), is(Decision.DENY));
    }

    @Test
    public void anonymousCallersFollowTheImplicitUserRole() {
        anonymousAccess.modified(Map.of("implicitUserRole", false));

        assertThat(permissions.hasAccess(ANONYMOUS), is(false));
        assertThat(permissions.check(LIMITED_TOOL, ANONYMOUS), is(Decision.DENY));
        assertThat(permissions.check(LIMITED_TOOL, USER), is(Decision.ALLOW));
    }

    @Test
    public void aUserWithoutRolesIsNotTreatedAsAnonymous() {
        assertThat(permissions.hasAccess(DELETED_USER), is(false));
        assertThat(permissions.check(LIMITED_TOOL, DELETED_USER), is(Decision.DENY));
    }

    @Test
    public void riskyToolNeedsConfirmationFromModelsAndSentences() {
        TestTool tool = new TestTool("unlock", ToolEffect.RISKY, ToolAccess.LIMITED, Set.of());

        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MODEL, null)), is(Decision.CONFIRM));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.SENTENCE, null)), is(Decision.CONFIRM));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MCP, null)), is(Decision.ALLOW));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.RULE, null)), is(Decision.ALLOW));
    }
}
