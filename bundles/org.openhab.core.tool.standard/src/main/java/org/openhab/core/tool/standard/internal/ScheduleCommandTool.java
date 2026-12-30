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

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.standard.internal.Schedules.Schedule;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ScheduleCommandTool} is a {@link Tool} that sends a command to an item later, once or every week.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = { Tool.class, ScheduleCommandTool.class }, immediate = true)
public class ScheduleCommandTool implements Tool {
    public static final String ID = "schedule-command";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H:mm[:ss]", Locale.ROOT);
    private static final int MAX_YEARS = 10;

    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final TimeZoneProvider timeZoneProvider;
    private final Schedules schedules;

    @Activate
    public ScheduleCommandTool(final @Reference ItemRegistry itemRegistry,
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
        return "Schedule Command";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return """
                Sends a command to an Item later, once or on some days of every week. Use it for requests such as \
                'turn off the light in 20 minutes' or 'open the blinds at 7 on weekdays'.
                Accepts the same commands as sending a command right away.""";
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        List<String> days = Arrays.stream(DayOfWeek.values()).map(DayOfWeek::name).toList();
        return List.of(new ToolInput("itemName", ToolInputType.STRING, "Item name", true),
                new ToolInput("command", ToolInputType.STRING, "Command to send, e.g. ON", true),
                new ToolInput("time", ToolInputType.STRING,
                        "When to send it: a delay such as PT20M or PT1H30M, a time of the day such as 07:00 "
                                + "(its next occurrence), or a date and time such as 2026-06-24T23:30",
                        true),
                ToolInput.list("days",
                        "To repeat it every week, the days to send it on; needs a time of the day. "
                                + "Leave it out to send the command only once.",
                        ToolInput.choice("day", "Day", days, true), false));
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.SCHEDULES;
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        ToolUtil.ItemAndPermission itemAndPermission = ToolUtil.resolveAndValidateItem(itemRegistry,
                itemPermissionResolver, params, context.caller());
        Item item = itemAndPermission.item();
        ToolUtil.parseCommand(itemAndPermission, params);
        String command = String.valueOf(params.get("command"));
        String timeText = String.valueOf(params.get("time")).trim();
        LocalTime timeOfDay = parseTimeOfDay(timeText);

        Schedule schedule;
        String repeat = "";
        if (params.get("days") instanceof List<?> list && !list.isEmpty()) {
            if (timeOfDay == null) {
                throw new ToolException("To repeat a command, 'time' must be a time of the day such as 07:00");
            }
            List<DayOfWeek> days = list.stream().map(day -> DayOfWeek.valueOf(String.valueOf(day))).distinct().sorted()
                    .toList();
            schedule = schedules.addWeekly(item, command, timeOfDay, days, context.caller());
            Locale locale = context.locale();
            repeat = " every " + days.stream()
                    .map(day -> day.getDisplayName(TextStyle.FULL, locale != null ? locale : Locale.getDefault()))
                    .collect(Collectors.joining(", ")) + ", next";
        } else {
            schedule = schedules.addOnce(item, command, parseTime(timeText, timeOfDay), context.caller());
        }
        ZonedDateTime nextRun = schedule.nextRun();
        return "Scheduled command '" + command + "' for item '" + item.getName() + "'" + repeat + " at "
                + (nextRun == null ? timeText
                        : ToolUtil.formatTimestamp(nextRun.withZoneSameInstant(timeZoneProvider.getTimeZone()),
                                context.locale()))
                + ". ID: " + schedule.uid();
    }

    private ZonedDateTime parseTime(String text, @Nullable LocalTime timeOfDay) throws ToolException {
        ZoneId zone = timeZoneProvider.getTimeZone();
        ZonedDateTime now = ZonedDateTime.now(zone);
        ZonedDateTime time;
        try {
            if (timeOfDay != null) {
                time = now.toLocalDate().atTime(timeOfDay).atZone(zone);
                if (!time.isAfter(now.plusSeconds(1))) {
                    time = now.toLocalDate().plusDays(1).atTime(timeOfDay).atZone(zone);
                }
            } else {
                time = ToolUtil.parseTime(text.startsWith("P") ? "+" + text : text, now, zone);
            }
            if (time.getNano() > 0) {
                time = time.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
            }
        } catch (DateTimeException | ArithmeticException e) {
            throw new ToolException("Invalid time '" + text + "'", e);
        }
        // Timers have a precision of seconds and never fire for the current one.
        if (!time.isAfter(now.plusSeconds(1))) {
            throw new ToolException("The time must be in the future, it is now " + now.truncatedTo(ChronoUnit.SECONDS));
        }
        if (time.isAfter(now.plusYears(MAX_YEARS))) {
            throw new ToolException("The time must be within the next " + MAX_YEARS + " years");
        }
        return time;
    }

    private static @Nullable LocalTime parseTimeOfDay(String text) {
        try {
            return LocalTime.parse(text, TIME);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
