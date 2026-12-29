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

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.standard.internal.Schedules.Schedule;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ScheduleCancelTool} is a {@link Tool} that cancels a command scheduled with the
 * {@link ScheduleCommandTool}. It cannot remove other rules.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class ScheduleCancelTool implements Tool {
    public static final String ID = "schedule-cancel";

    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final Schedules schedules;

    @Activate
    public ScheduleCancelTool(final @Reference ItemRegistry itemRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver, final @Reference Schedules schedules) {
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.schedules = schedules;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Cancel Scheduled Command";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return "Cancels a command scheduled with the '" + ScheduleCommandTool.ID + "' tool.";
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(new ToolInput("id", ToolInputType.STRING,
                "ID of the scheduled command, as returned by '" + ScheduleListTool.ID + "'", true));
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.SCHEDULES;
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        String id = String.valueOf(params.get("id")).trim();
        ToolCaller caller = context.caller();
        for (Schedule schedule : schedules.getAll(caller)) {
            // Owners can always cancel their schedules, as these count towards their limit.
            if (schedule.uid().equals(id) && (schedule.isOwnedBy(caller) || canCommand(schedule.itemName(), caller))
                    && schedules.remove(id)) {
                return "Cancelled command '" + schedule.command() + "' for item '" + schedule.itemName() + "'.";
            }
        }
        throw new ToolException("There is no scheduled command with the ID '" + id + "'");
    }

    private boolean canCommand(String itemName, ToolCaller caller) {
        Item item = itemRegistry.get(itemName);
        return item != null && itemPermissionResolver.getPermission(item, caller) == ItemPermission.READ_WRITE;
    }
}
