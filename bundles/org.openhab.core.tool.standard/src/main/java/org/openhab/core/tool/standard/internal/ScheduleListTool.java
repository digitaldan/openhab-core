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

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.standard.internal.Schedules.Schedule;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ScheduleListTool} is a {@link Tool} that lists the commands scheduled with the
 * {@link ScheduleCommandTool}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class ScheduleListTool implements Tool {
    public static final String ID = "schedule-list";

    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final TimeZoneProvider timeZoneProvider;
    private final Schedules schedules;

    @Activate
    public ScheduleListTool(final @Reference ItemRegistry itemRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver,
            final @Reference TimeZoneProvider timeZoneProvider, final @Reference Schedules schedules) {
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.timeZoneProvider = timeZoneProvider;
        this.schedules = schedules;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "List Scheduled Commands";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return "Lists the commands scheduled with the '" + ScheduleCommandTool.ID
                + "' tool, with their ID and the next time they are sent.";
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.SCHEDULES;
    }

    @Override
    public ToolEffect getEffect() {
        return ToolEffect.READ;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of();
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        StringBuilder result = new StringBuilder();
        ToolCaller caller = context.caller();
        for (Schedule schedule : schedules.getAll(caller)) {
            Item item = itemRegistry.get(schedule.itemName());
            if (item != null && !itemPermissionResolver.isAccessible(item, caller)) {
                // A hidden item is shown like one that does not exist.
                item = null;
            }
            // Owners always see their schedules, as these count towards their limit, but only what they entered.
            if (item == null && !schedule.isOwnedBy(caller)) {
                continue;
            }
            result.append("- ").append(schedule.uid()).append(": '").append(schedule.command()).append("' to ")
                    .append(schedule.itemName());
            String label = item == null ? null : item.getLabel();
            if (label != null && !label.isBlank()) {
                result.append(" \"").append(label).append("\"");
            }
            ZonedDateTime nextRun = schedule.nextRun();
            if (!schedule.enabled()) {
                result.append(", disabled");
            } else if (nextRun != null) {
                result.append(schedule.once() ? ", once at " : ", repeated, next at ").append(ToolUtil.formatTimestamp(
                        nextRun.withZoneSameInstant(timeZoneProvider.getTimeZone()), context.locale()));
            }
            result.append("\n");
        }
        return result.isEmpty() ? "No commands are scheduled." : result.toString().trim();
    }
}
