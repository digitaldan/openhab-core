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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.openhab.core.auth.Role;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupRegistry;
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

    /** A request from a trusted network has the user role, but no user. */
    private static final ToolCaller TRUSTED_NETWORK = new ToolCaller(ToolSource.MODEL, null, Set.of(Role.USER), null);
    /** The console has no user either. */
    private static final ToolCaller CONSOLE = new ToolCaller(ToolSource.MODEL, null, Set.of(Role.ADMIN), null);
    private static final List<ToolCaller> ALL = List.of(ANONYMOUS, TRUSTED_NETWORK, USER, ADMIN, CONSOLE, DELETED_USER);

    private static final String GROUP = "group";
    private static final TestTool TOOL = TestTool.inGroup(GROUP);

    private final AnonymousAccess anonymousAccess = new AnonymousAccess(Map.of());

    private ToolPermissionsImpl permissions(ToolAccess access) {
        return permissions(new TestGroup(GROUP, access));
    }

    private ToolPermissionsImpl permissions(ToolGroup group) {
        return new ToolPermissionsImpl(anonymousAccess, new TestGroupRegistry(Map.of(), group));
    }

    private static Stream<Arguments> access() {
        return Stream.of( //
                Arguments.of(ToolAccess.OFF, List.of()), //
                Arguments.of(ToolAccess.EVERYONE, List.of(ANONYMOUS, TRUSTED_NETWORK, USER, ADMIN, CONSOLE)), //
                Arguments.of(ToolAccess.USERS, List.of(USER, ADMIN, CONSOLE)), //
                Arguments.of(ToolAccess.ADMINISTRATORS, List.of(ADMIN, CONSOLE)));
    }

    @ParameterizedTest
    @MethodSource("access")
    public void theAccessOfTheGroupDecidesWhoMayUseATool(ToolAccess access, List<ToolCaller> allowed) {
        ToolPermissionsImpl permissions = permissions(access);

        for (ToolCaller caller : ALL) {
            boolean isAllowed = allowed.contains(caller);
            assertThat(caller.toString(), permissions.check(TOOL, caller),
                    is(isAllowed ? Decision.ALLOW : Decision.DENY));
            assertThat(caller.toString(), permissions.isAllowed(GROUP, caller), is(isAllowed));
        }
    }

    @ParameterizedTest
    @CsvSource({ "ADMINISTRATORS,EVERYONE,ALLOW", "EVERYONE,ADMINISTRATORS,DENY", "EVERYONE,OFF,DENY",
            "EVERYONE,invalid,DENY", "OFF,EVERYONE,DENY" })
    public void theAccessOfAToolReplacesTheOneOfItsGroupUnlessThatIsOff(ToolAccess group, String tool,
            Decision expected) {
        ToolGroupRegistry groups = new TestGroupRegistry(Map.of(GROUP + "..send", tool),
                new TestGroup(GROUP, group, false, true));
        Tool send = mock(Tool.class);
        when(send.getGroup()).thenReturn(GROUP);
        when(send.getAccessName()).thenReturn("send");
        when(send.getEffect()).thenReturn(ToolEffect.CHANGE);

        assertThat(new ToolPermissionsImpl(anonymousAccess, groups).check(send, USER), is(expected));
    }

    @Test
    public void nobodyMayUseAnUnknownGroup() {
        ToolPermissionsImpl permissions = permissions(ToolAccess.EVERYONE);

        for (ToolCaller caller : ALL) {
            assertThat(permissions.check(TestTool.inGroup("unknown"), caller), is(Decision.DENY));
            assertThat(permissions.check(TestTool.inGroup(null), caller), is(Decision.DENY));
            assertThat(permissions.isAllowed("unknown", caller), is(false));
        }
    }

    @Test
    public void theImplicitUserRoleDecidesAboutRequestsWithoutALogin() {
        anonymousAccess.modified(Map.of("implicitUserRole", false));
        ToolPermissionsImpl permissions = permissions(ToolAccess.EVERYONE);

        assertThat(permissions.hasAccess(ANONYMOUS), is(false));
        assertThat(permissions.check(TOOL, ANONYMOUS), is(Decision.DENY));
        assertThat(permissions.check(TOOL, TRUSTED_NETWORK), is(Decision.ALLOW));
        assertThat(permissions.check(TOOL, USER), is(Decision.ALLOW));
    }

    @Test
    public void aUserWithoutRolesIsNotTreatedAsAnonymous() {
        assertThat(permissions(ToolAccess.EVERYONE).hasAccess(DELETED_USER), is(false));
    }

    @Test
    public void theAccessOfAToolReplacesTheOneOfItsGroup() {
        ToolPermissionsImpl permissions = permissions(new TestGroup(GROUP, ToolAccess.USERS, false, true));

        assertThat(permissions.check(toolWithAccess(null), USER), is(Decision.ALLOW));
        assertThat(permissions.check(toolWithAccess(ToolAccess.ADMINISTRATORS), USER), is(Decision.DENY));
        assertThat(permissions.check(toolWithAccess(ToolAccess.OFF), ADMIN), is(Decision.DENY));
        assertThat(permissions.check(toolWithAccess(null), ANONYMOUS), is(Decision.DENY));
        assertThat(permissions.check(toolWithAccess(ToolAccess.EVERYONE), ANONYMOUS), is(Decision.ALLOW));
    }

    @Test
    public void theAccessOfAToolIsIgnoredUnlessItsGroupSupportsIt() {
        TestTool open = toolWithAccess(ToolAccess.EVERYONE);

        assertThat(permissions(new TestGroup(GROUP, ToolAccess.OFF, false, true)).check(open, ADMIN),
                is(Decision.DENY));
        assertThat(permissions(ToolAccess.ADMINISTRATORS).check(open, USER), is(Decision.DENY));
        assertThat(permissions(new TestGroup(GROUP, ToolAccess.ADMINISTRATORS, true, true)).check(open, USER),
                is(Decision.DENY));
    }

    @Test
    public void riskyToolNeedsConfirmationFromModelsAndSentences() {
        ToolPermissionsImpl permissions = permissions(ToolAccess.EVERYONE);
        TestTool tool = new TestTool("unlock", ToolEffect.RISKY, GROUP, null, Set.of());

        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MODEL, null)), is(Decision.CONFIRM));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.SENTENCE, null)), is(Decision.CONFIRM));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.MCP, null)), is(Decision.ALLOW));
        assertThat(permissions.check(tool, ToolCaller.anonymous(ToolSource.RULE, null)), is(Decision.ALLOW));
    }

    private static TestTool toolWithAccess(@Nullable ToolAccess access) {
        return new TestTool("tool", ToolEffect.CHANGE, GROUP, access, Set.of());
    }
}
