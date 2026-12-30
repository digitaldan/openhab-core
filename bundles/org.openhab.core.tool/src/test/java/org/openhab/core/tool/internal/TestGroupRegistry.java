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

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupProvider;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;

/**
 * A {@link ToolGroupRegistryImpl} for tests, with the given groups.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
class TestGroupRegistry extends ToolGroupRegistryImpl {

    final Configuration configuration;

    TestGroupRegistry(Map<String, Object> config, ToolGroup... groups) {
        this(mock(Configuration.class), config, groups);
    }

    private TestGroupRegistry(Configuration configuration, Map<String, Object> config, ToolGroup... groups) {
        super(configurationAdmin(configuration), config);
        this.configuration = configuration;
        addProvider(new Groups(List.of(groups)));
    }

    private static ConfigurationAdmin configurationAdmin(Configuration configuration) {
        ConfigurationAdmin configurationAdmin = mock(ConfigurationAdmin.class);
        try {
            when(configurationAdmin.getConfiguration(eq(CONFIGURATION_PID), isNull())).thenReturn(configuration);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return configurationAdmin;
    }

    private static class Groups extends AbstractProvider<ToolGroup> implements ToolGroupProvider {
        private final List<ToolGroup> groups;

        Groups(List<ToolGroup> groups) {
            this.groups = groups;
        }

        @Override
        public Collection<ToolGroup> getAll() {
            return groups;
        }
    }
}
