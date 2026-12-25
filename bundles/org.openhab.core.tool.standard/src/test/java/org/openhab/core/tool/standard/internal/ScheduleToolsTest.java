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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.ItemNotFoundException;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.library.items.SwitchItem;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.tool.UnrecoverableToolException;
import org.openhab.core.tool.standard.internal.Schedules.Schedule;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;

/**
 * Test class for {@link ScheduleCommandTool}, {@link ScheduleListTool} and {@link ScheduleCancelTool}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ScheduleToolsTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);

    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final ItemRegistry itemRegistry = mock(ItemRegistry.class);
    private final ItemPermissionResolver itemPermissionResolver = mock(ItemPermissionResolver.class);
    private final TimeZoneProvider timeZoneProvider = mock(TimeZoneProvider.class);
    private final SwitchItem item = new SwitchItem("Light");

    private @NonNullByDefault({}) Schedules schedules;
    private @NonNullByDefault({}) ScheduleCommandTool commandTool;
    private @NonNullByDefault({}) ScheduleListTool listTool;
    private @NonNullByDefault({}) ScheduleCancelTool cancelTool;

    @BeforeEach
    public void setUp() throws ItemNotFoundException {
        RuleRegistry ruleRegistry = mock(RuleRegistry.class);
        SchedulesTest.mockRules(ruleRegistry, rules);
        when(itemRegistry.getItem("Light")).thenReturn(item);
        when(itemRegistry.get("Light")).thenReturn(item);
        when(itemPermissionResolver.getPermission(any(), any())).thenReturn(ItemPermission.READ_WRITE);
        when(itemPermissionResolver.isAccessible(any(), any())).thenCallRealMethod();
        when(timeZoneProvider.getTimeZone()).thenReturn(ZoneId.systemDefault());

        RuleManager ruleManager = mock(RuleManager.class);
        when(ruleManager.isEnabled(any())).thenReturn(true);
        schedules = new Schedules(ruleRegistry, ruleManager);
        commandTool = new ScheduleCommandTool(itemRegistry, itemPermissionResolver, timeZoneProvider, schedules);
        listTool = new ScheduleListTool(itemRegistry, itemPermissionResolver, timeZoneProvider, schedules);
        cancelTool = new ScheduleCancelTool(itemRegistry, itemPermissionResolver, schedules);
    }

    @ParameterizedTest
    @ValueSource(strings = { "PT20M", "+PT20M" })
    public void delaySchedulesOnce(String time) throws ToolException {
        ZonedDateTime expected = ZonedDateTime.now().plusMinutes(20);

        String result = commandTool.call(Map.of("itemName", "Light", "command", "OFF", "time", time), CONTEXT);

        Schedule schedule = schedules.getAll().getFirst();
        assertTrue(schedule.once());
        assertTrue(result.startsWith("Scheduled command 'OFF' for item 'Light' at "), result);
        assertTrue(result.endsWith("ID: " + schedule.uid()), result);
        assertNear(expected, schedule);
    }

    @Test
    public void timeOfDaySchedulesTheNextOccurrence() throws ToolException {
        ZonedDateTime anHourAgo = ZonedDateTime.now().minusHours(1);

        commandTool.call(Map.of("itemName", "Light", "command", "OFF", "time",
                "%d:%02d".formatted(anHourAgo.getHour(), anHourAgo.getMinute())), CONTEXT);

        Schedule schedule = schedules.getAll().getFirst();
        assertTrue(schedule.once());
        ZonedDateTime nextRun = Objects.requireNonNull(schedule.nextRun());
        assertTrue(nextRun.isAfter(ZonedDateTime.now()));
        assertEquals(LocalTime.of(anHourAgo.getHour(), anHourAgo.getMinute()), nextRun.toLocalTime());
    }

    @Test
    public void timeIsInTheTimeZoneOfOpenHAB() throws ToolException {
        ZoneId zone = ZoneId.of("Pacific/Kiritimati");
        when(timeZoneProvider.getTimeZone()).thenReturn(zone);
        ZonedDateTime expected = ZonedDateTime.now(zone).plusDays(3);

        commandTool.call(Map.of("itemName", "Light", "command", "OFF", "time", expected.toLocalDateTime().toString()),
                CONTEXT);

        assertNear(expected, schedules.getAll().getFirst());
    }

    @Test
    public void daysRepeatTheCommand() throws ToolException {
        String result = commandTool.call(
                Map.of("itemName", "Light", "command", "ON", "time", "07:00", "days", List.of("SATURDAY", "MONDAY")),
                CONTEXT);

        Schedule schedule = schedules.getAll().getFirst();
        assertFalse(schedule.once());
        assertTrue(List.of(DayOfWeek.MONDAY, DayOfWeek.SATURDAY)
                .contains(Objects.requireNonNull(schedule.nextRun()).getDayOfWeek()));
        assertTrue(result.contains(" every Monday, Saturday, next at "), result);
    }

    @ParameterizedTest
    @ValueSource(strings = { "-PT5M", "PT0S", "now", "2020-01-01T10:00", "9999-01-01T10:00", "PT99999999999H",
            "tomorrow", "25:00", "" })
    public void invalidTimesAreRejected(String time) {
        assertThrows(ToolException.class,
                () -> commandTool.call(Map.of("itemName", "Light", "command", "OFF", "time", time), CONTEXT));
        assertTrue(rules.isEmpty());
    }

    @Test
    public void daysNeedATimeOfDay() {
        assertThrows(ToolException.class,
                () -> commandTool.call(
                        Map.of("itemName", "Light", "command", "OFF", "time", "PT5M", "days", List.of("MONDAY")),
                        CONTEXT));
        assertTrue(rules.isEmpty());
    }

    @Test
    public void commandAndPermissionAreChecked() {
        assertThrows(ToolException.class,
                () -> commandTool.call(Map.of("itemName", "Light", "command", "PLAY", "time", "PT5M"), CONTEXT));
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);
        assertThrows(UnrecoverableToolException.class,
                () -> commandTool.call(Map.of("itemName", "Light", "command", "ON", "time", "PT5M"), CONTEXT));
        assertTrue(rules.isEmpty());
    }

    @Test
    public void listShowsAccessibleItemsOnly() throws ToolException {
        assertEquals("No commands are scheduled.", listTool.call(Map.of(), CONTEXT));
        Schedule schedule = schedules.addOnce(item, "OFF", ZonedDateTime.now().plusHours(1));

        String result = listTool.call(Map.of(), CONTEXT);
        assertTrue(result.startsWith("- " + schedule.uid() + ": 'OFF' to Light, once at "), result);

        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        assertEquals("No commands are scheduled.", listTool.call(Map.of(), CONTEXT));
    }

    @Test
    public void cancelRemovesTheSchedule() throws ToolException {
        Schedule schedule = schedules.addOnce(item, "OFF", ZonedDateTime.now().plusHours(1));

        assertEquals("Cancelled command 'OFF' for item 'Light'.",
                cancelTool.call(Map.of("id", schedule.uid()), CONTEXT));
        assertTrue(rules.isEmpty());
        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", schedule.uid()), CONTEXT));
    }

    @Test
    public void cancelNeedsWriteAccess() throws ToolException {
        Schedule schedule = schedules.addOnce(item, "OFF", ZonedDateTime.now().plusHours(1));
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);

        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", schedule.uid()), CONTEXT));
        assertEquals(1, rules.size());
    }

    private static void assertNear(ZonedDateTime expected, Schedule schedule) {
        ZonedDateTime nextRun = schedule.nextRun();
        assertNotNull(nextRun);
        assertTrue(Duration.between(expected, nextRun).abs().toSeconds() < 30, expected + " <> " + nextRun);
    }
}
