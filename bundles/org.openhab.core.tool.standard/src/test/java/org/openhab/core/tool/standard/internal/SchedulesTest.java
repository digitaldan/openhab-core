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

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.RuleStatusInfo;
import org.openhab.core.automation.events.RuleStatusInfoEvent;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.library.items.SwitchItem;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.standard.internal.Schedules.Schedule;

/**
 * Test class for {@link Schedules}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class SchedulesTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    // a Wednesday
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 6, 24, 12, 0, 0, 0, ZONE);

    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final RuleRegistry ruleRegistry = mock(RuleRegistry.class);
    private final RuleManager ruleManager = mock(RuleManager.class);
    private final SwitchItem item = new SwitchItem("Light");
    private final Clock clock = mock(Clock.class);

    private @NonNullByDefault({}) Schedules schedules;

    @BeforeEach
    public void setUp() {
        mockRules(ruleRegistry, rules);
        when(ruleManager.isEnabled(any())).thenReturn(true);
        when(clock.getZone()).thenReturn(ZONE);
        setTime(NOW);
        schedules = new Schedules(ruleRegistry, ruleManager, clock);
    }

    static void mockRules(RuleRegistry ruleRegistry, Map<String, Rule> rules) {
        when(ruleRegistry.stream()).thenAnswer(invocation -> List.copyOf(rules.values()).stream());
        when(ruleRegistry.get(any())).thenAnswer(invocation -> rules.get(invocation.getArgument(0)));
        when(ruleRegistry.remove(any())).thenAnswer(invocation -> rules.remove(invocation.getArgument(0)));
        when(ruleRegistry.add(any())).thenAnswer(invocation -> {
            Rule rule = invocation.getArgument(0);
            rules.put(rule.getUID(), rule);
            return rule;
        });
    }

    @Test
    public void addOnceCreatesScheduleRule() throws ToolException {
        item.setLabel("Kitchen Light");

        Schedule schedule = schedules.addOnce(item, "OFF",
                NOW.plusMinutes(20).withZoneSameInstant(ZoneId.of("America/New_York")));

        assertEquals(NOW.plusMinutes(20), schedule.nextRun());
        assertTrue(schedule.once());
        Rule rule = Objects.requireNonNull(rules.get(schedule.uid()));
        assertEquals("Kitchen Light: OFF", rule.getName());
        assertEquals(Set.of("Schedule"), rule.getTags());
        assertEquals("timer.GenericCronTrigger", rule.getTriggers().getFirst().getTypeUID());
        assertEquals("0 20 12 24 6 ? 2026", rule.getTriggers().getFirst().getConfiguration().get("cronExpression"));
        assertEquals("core.ItemCommandAction", rule.getActions().getFirst().getTypeUID());
        assertEquals(Map.of("itemName", "Light", "command", "OFF"),
                rule.getActions().getFirst().getConfiguration().getProperties());
    }

    @Test
    public void addWeeklyRunsOnTheNextOfTheDays() throws ToolException {
        Schedule schedule = schedules.addWeekly(item, "ON", LocalTime.of(7, 0),
                List.of(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY));

        assertFalse(schedule.once());
        assertEquals(NOW.plusDays(2).withHour(7), schedule.nextRun());
        Rule rule = Objects.requireNonNull(rules.get(schedule.uid()));
        assertEquals("0 0 7 ? * MON,WED,FRI", rule.getTriggers().getFirst().getConfiguration().get("cronExpression"));
    }

    @Test
    public void getAllReturnsTheNextOneFirst() throws ToolException {
        Schedule later = schedules.addOnce(item, "OFF", NOW.plusHours(2));
        Schedule sooner = schedules.addOnce(item, "ON", NOW.plusHours(1));
        rules.put("other", RuleBuilder.create("other").build());

        assertEquals(List.of(sooner, later), schedules.getAll());
    }

    @Test
    public void rulesOfTheUserAreNotRemoved() {
        rules.put("other", RuleBuilder.create("other").withTags("Schedule").build());

        assertFalse(schedules.remove("other"));
        assertTrue(rules.containsKey("other"));
    }

    @Test
    public void onceIsRemovedAfterItRan() throws ToolException {
        String uid = schedules.addOnce(item, "OFF", NOW.plusMinutes(20)).uid();
        status(uid, RuleStatus.IDLE);
        assertTrue(rules.containsKey(uid));

        setTime(NOW.plusMinutes(20));
        status(uid, RuleStatus.IDLE);
        assertTrue(rules.containsKey(uid), "The rule has not run yet");

        status(uid, RuleStatus.RUNNING);
        status(uid, RuleStatus.IDLE);
        assertFalse(rules.containsKey(uid));
    }

    @Test
    public void onceIsKeptWhenRunByHandBeforeItsTime() throws ToolException {
        String uid = schedules.addOnce(item, "OFF", NOW.plusMinutes(20)).uid();

        status(uid, RuleStatus.RUNNING);
        status(uid, RuleStatus.IDLE);

        assertTrue(rules.containsKey(uid));
    }

    @Test
    public void weeklyIsKeptAfterItRan() throws ToolException {
        String uid = schedules.addWeekly(item, "ON", LocalTime.of(7, 0), List.of(DayOfWeek.FRIDAY)).uid();
        setTime(NOW.plusDays(2).withHour(7));

        status(uid, RuleStatus.RUNNING);
        status(uid, RuleStatus.IDLE);

        assertTrue(rules.containsKey(uid));
    }

    @Test
    public void missedOnceIsRemovedOnStart() throws ToolException {
        String missed = schedules.addOnce(item, "OFF", NOW.plusMinutes(20)).uid();
        String pending = schedules.addOnce(item, "OFF", NOW.plusHours(3)).uid();
        setTime(NOW.plusHours(1));

        new Schedules(ruleRegistry, ruleManager, clock);

        assertFalse(rules.containsKey(missed));
        assertTrue(rules.containsKey(pending));
    }

    @Test
    public void missedOnceIsRemovedWhenItsRuleIsLoadedLater() throws ToolException {
        String uid = schedules.addOnce(item, "OFF", NOW.plusMinutes(20)).uid();
        setTime(NOW.plusHours(1));

        status(uid, RuleStatus.IDLE);

        assertFalse(rules.containsKey(uid));
    }

    @Test
    public void numberOfSchedulesIsLimited() throws ToolException {
        for (int i = 0; i < Schedules.MAX_SCHEDULES; i++) {
            schedules.addOnce(item, "OFF", NOW.plusMinutes(20));
        }

        assertThrows(ToolException.class, () -> schedules.addOnce(item, "OFF", NOW.plusMinutes(20)));
        assertEquals(Schedules.MAX_SCHEDULES, rules.size());
    }

    private void setTime(ZonedDateTime time) {
        Instant instant = time.toInstant();
        when(clock.instant()).thenReturn(instant.plus(Duration.ofMillis(5)));
    }

    private void status(String uid, RuleStatus status) {
        schedules.receive(new RuleStatusInfoEvent("topic", "", null, new RuleStatusInfo(status), uid));
    }
}
