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

import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.common.registry.AbstractRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolProvider;
import org.openhab.core.tool.ToolRegistry;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ToolRegistryImpl} is the implementation of the {@link ToolRegistry}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolRegistry.class, immediate = true)
public class ToolRegistryImpl extends AbstractRegistry<Tool, String, ToolProvider> implements ToolRegistry {

    private final Logger logger = LoggerFactory.getLogger(ToolRegistryImpl.class);
    private final ToolPermissions permissions;

    @Activate
    public ToolRegistryImpl(final @Reference ToolPermissions permissions) {
        super(ToolProvider.class);
        this.permissions = permissions;
    }

    @Override
    public List<Tool> getTools(ToolCaller caller, Set<String> tags) {
        return stream().filter(tool -> isOffered(tool, caller, tags)).sorted(Comparator.comparing(Tool::getUID))
                .toList();
    }

    private boolean isOffered(Tool tool, ToolCaller caller, Set<String> tags) {
        try {
            return (tags.isEmpty() || tool.getTags().stream().anyMatch(tags::contains))
                    && permissions.check(tool, caller) != ToolPermissions.Decision.DENY;
        } catch (RuntimeException e) {
            logger.warn("Leaving out tool '{}' because it failed", tool.getUID(), e);
            return false;
        }
    }
}
