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
package org.openhab.core.tool.standard.internal;

import java.util.Collection;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.Module;
import org.openhab.core.automation.handler.BaseModuleHandlerFactory;
import org.openhab.core.automation.handler.ModuleHandler;
import org.openhab.core.automation.handler.ModuleHandlerFactory;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ScheduleModuleHandlerFactory} creates the handlers of the action that sends a scheduled command.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ModuleHandlerFactory.class)
public class ScheduleModuleHandlerFactory extends BaseModuleHandlerFactory {

    private static final Collection<String> TYPES = List.of(Schedules.COMMAND_ACTION);

    private final ScheduleCommandTool tool;
    private final Schedules schedules;
    private final ToolPermissions toolPermissions;
    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final UserRegistry userRegistry;
    private final EventPublisher eventPublisher;

    @Activate
    public ScheduleModuleHandlerFactory(final @Reference ScheduleCommandTool tool, final @Reference Schedules schedules,
            final @Reference ToolPermissions toolPermissions, final @Reference ItemRegistry itemRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver, final @Reference UserRegistry userRegistry,
            final @Reference EventPublisher eventPublisher) {
        this.tool = tool;
        this.schedules = schedules;
        this.toolPermissions = toolPermissions;
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.userRegistry = userRegistry;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Deactivate
    protected void deactivate() {
        super.deactivate();
    }

    @Override
    public Collection<String> getTypes() {
        return TYPES;
    }

    @Override
    protected @Nullable ModuleHandler internalCreate(Module module, String ruleUID) {
        if (module instanceof Action action && Schedules.COMMAND_ACTION.equals(module.getTypeUID())) {
            return new ScheduledCommandActionHandler(action, ruleUID, tool, schedules, toolPermissions, itemRegistry,
                    itemPermissionResolver, userRegistry, eventPublisher);
        }
        return null;
    }
}
