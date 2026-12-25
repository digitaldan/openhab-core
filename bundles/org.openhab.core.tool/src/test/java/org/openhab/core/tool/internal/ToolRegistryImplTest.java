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
import static org.hamcrest.Matchers.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolProvider;
import org.openhab.core.tool.ToolSource;
import org.osgi.framework.Constants;

/**
 * Tests for {@link ToolRegistryImpl} and {@link ToolServiceProvider}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolRegistryImplTest {

    private final ToolServiceProvider provider = new ToolServiceProvider();
    private final TestRegistry registry = new TestRegistry();

    @BeforeEach
    public void setUp() {
        registry.add(provider);
    }

    @Test
    public void toolServicesAreAddedAndRemoved() {
        TestTool tool = new TestTool("light");

        provider.addTool(tool, Map.of());
        assertThat(registry.get("light"), is(tool));

        provider.removeTool(tool, Map.of());
        assertThat(registry.get("light"), is(nullValue()));
    }

    @Test
    public void getToolsFiltersByTagAndPermission() {
        provider.addTool(new TestTool("b-light", ToolEffect.CHANGE, ToolAccess.LIMITED, Set.of("home")), Map.of());
        provider.addTool(new TestTool("a-state", ToolEffect.READ, ToolAccess.LIMITED, Set.of("home", "local")),
                Map.of());
        provider.addTool(new TestTool("admin", ToolEffect.READ, ToolAccess.FULL, Set.of("home")), Map.of());
        provider.addTool(new TestTool("weather", ToolEffect.READ, ToolAccess.LIMITED, Set.of("external")), Map.of());

        ToolCaller user = ToolCaller.anonymous(ToolSource.MODEL, null);

        assertThat(registry.getTools(user, Set.of()).stream().map(Tool::getUID).toList(),
                contains("a-state", "b-light", "weather"));
        assertThat(registry.getTools(user, Set.of("home")).stream().map(Tool::getUID).toList(),
                contains("a-state", "b-light"));
        assertThat(registry.getTools(user, Set.of("local")).stream().map(Tool::getUID).toList(), contains("a-state"));
    }

    @Test
    public void toolWithTheHighestRankingIsProvided() {
        TestTool older = new TestTool("light", ToolEffect.CHANGE, ToolAccess.LIMITED, Set.of());
        TestTool newer = new TestTool("light", ToolEffect.READ, ToolAccess.LIMITED, Set.of());

        provider.addTool(newer, Map.of(Constants.SERVICE_RANKING, 10, Constants.SERVICE_ID, 2L));
        provider.addTool(older, Map.of(Constants.SERVICE_ID, 1L));
        assertThat(registry.get("light"), is(sameInstance(newer)));

        provider.removeTool(newer, Map.of(Constants.SERVICE_ID, 2L));
        assertThat(registry.get("light"), is(sameInstance(older)));

        provider.removeTool(older, Map.of(Constants.SERVICE_ID, 1L));
        assertThat(registry.get("light"), is(nullValue()));
    }

    @Test
    public void removingAToolThatIsNotProvidedKeepsTheProvidedOne() {
        TestTool older = new TestTool("light", ToolEffect.CHANGE, ToolAccess.LIMITED, Set.of());
        TestTool newer = new TestTool("light", ToolEffect.READ, ToolAccess.LIMITED, Set.of());

        provider.addTool(older, Map.of(Constants.SERVICE_ID, 1L));
        provider.addTool(newer, Map.of(Constants.SERVICE_RANKING, 10, Constants.SERVICE_ID, 2L));
        provider.removeTool(older, Map.of(Constants.SERVICE_ID, 1L));

        assertThat(registry.get("light"), is(sameInstance(newer)));
    }

    @Test
    public void getToolsLeavesOutToolsThatFail() {
        provider.addTool(new TestTool("light"), Map.of());
        provider.addTool(new BrokenTool("broken"), Map.of());

        assertThat(registry.getTools(ToolCaller.anonymous(ToolSource.MODEL, null), Set.of()).stream().map(Tool::getUID)
                .toList(), contains("light"));
    }

    private static class BrokenTool implements Tool {

        private final String uid;

        BrokenTool(String uid) {
            this.uid = uid;
        }

        @Override
        public String getUID() {
            return uid;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return uid;
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return uid;
        }

        @Override
        public List<ToolInput> getInputs(@Nullable Locale locale) {
            throw new IllegalStateException("broken");
        }

        @Override
        public ToolEffect getEffect() {
            throw new IllegalStateException("broken");
        }

        @Override
        public String call(Map<String, Object> inputs, ToolContext context) {
            return uid;
        }
    }

    private static class TestRegistry extends ToolRegistryImpl {

        TestRegistry() {
            super(new ToolPermissionsImpl(new AnonymousAccess(Map.of()), Map.of("fullAccess", true)));
        }

        void add(ToolProvider toolProvider) {
            addProvider(toolProvider);
        }
    }
}
