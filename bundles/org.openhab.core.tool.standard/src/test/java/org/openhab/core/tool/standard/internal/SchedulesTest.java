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
import org.openhab.core.auth.Role;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.RuleStatusInfo;
import org.openhab.core.automation.events.RuleStatusInfoEvent;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.library.items.StringItem;
import org.openhab.core.library.items.SwitchItem;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolSource;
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
    private static final ToolCaller CALLER = ToolCaller.anonymous(ToolSource.MODEL, null);
    private static final ToolCaller ALICE = new ToolCaller(ToolSource.MCP, "alice", Set.of(Role.USER), null);
    private static final ToolCaller BOB = new ToolCaller(ToolSource.MODEL, "bob", Set.of(Role.USER), null);
    private static final ToolCaller ADMIN = new ToolCaller(ToolSource.MODEL, "admin", Set.of(Role.ADMIN), null);

    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final RuleRegistry ruleRegistry = mock(RuleRegistry.class);
    private final RuleManager ruleManager = mock(RuleManager.class);
    private final ToolPermissions toolPermissions = mock(ToolPermissions.class);
    private final SwitchItem item = new SwitchItem("Light");
    private final Clock clock = mock(Clock.class);

    private @NonNullByDefault({}) Schedules schedules;

    @BeforeEach
    public void setUp() {
        mockRules(ruleRegistry, rules);
        when(ruleManager.isEnabled(any())).thenReturn(true);
        when(clock.getZone()).thenReturn(ZONE);
        setTime(NOW);
        schedules = new Schedules(ruleRegistry, ruleManager, toolPermissions, clock);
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
                NOW.plusMinutes(20).withZoneSameInstant(ZoneId.of("America/New_York")), CALLER);

        assertEquals(NOW.plusMinutes(20), schedule.nextRun());
        assertTrue(schedule.once());
        Rule rule = Objects.requireNonNull(rules.get(schedule.uid()));
        assertEquals("Kitchen Light: OFF", rule.getName());
        assertEquals(Set.of("Schedule"), rule.getTags());
        assertEquals("timer.GenericCronTrigger", rule.getTriggers().getFirst().getTypeUID());
        assertEquals("0 20 12 24 6 ? 2026", rule.getTriggers().getFirst().getConfiguration().get("cronExpression"));
        assertEquals("tool.ScheduledCommandAction", rule.getActions().getFirst().getTypeUID());
        assertEquals(Map.of("itemName", "Light", "command", "OFF", "source", "MODEL"),
                rule.getActions().getFirst().getConfiguration().getProperties());
    }

    @Test
    public void scheduleStoresItsOwner() throws ToolException {
        Schedule schedule = schedules.addOnce(item, "OFF", NOW.plusMinutes(20), ALICE);

        assertEquals("alice", schedule.owner());
        assertEquals(Map.of("itemName", "Light", "command", "OFF", "source", "MCP", "owner", "alice"), Objects
                .requireNonNull(rules.get(schedule.uid())).getActions().getFirst().getConfiguration().getProperties());
    }

    @Test
    public void longCommandsAreRejected() throws ToolException {
        StringItem text = new StringItem("Text");

        assertThrows(ToolException.class, () -> schedules.addOnce(text, "x".repeat(Schedules.MAX_COMMAND_LENGTH + 1),
                NOW.plusMinutes(20), CALLER));
        assertTrue(rules.isEmpty());

        schedules.addOnce(text, "x".repeat(Schedules.MAX_COMMAND_LENGTH), NOW.plusMinutes(20), CALLER);
        assertEquals(1, rules.size());
    }

    @Test
    public void addWeeklyRunsOnTheNextOfTheDays() throws ToolException {
        Schedule schedule = schedules.addWeekly(item, "ON", LocalTime.of(7, 0),
                List.of(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), CALLER);

        assertFalse(schedule.once());
        assertEquals(NOW.plusDays(2).withHour(7), schedule.nextRun());
        Rule rule = Objects.requireNonNull(rules.get(schedule.uid()));
        assertEquals("0 0 7 ? * MON,WED,FRI", rule.getTriggers().getFirst().getConfiguration().get("cronExpression"));
    }

    @Test
    public void getAllReturnsTheNextOneFirst() throws ToolException {
        Schedule later = schedules.addOnce(item, "OFF", NOW.plusHours(2), CALLER);
        Schedule sooner = schedules.addOnce(item, "ON", NOW.plusHours(1), CALLER);
        rules.put("other", RuleBuilder.create("other").build());

        assertEquals(List.of(sooner, later), schedules.getAll(CALLER));
    }

    @Test
    public void getAllReturnsOwnSchedulesAndThoseWithoutAUser() throws ToolException {
        Schedule ofAlice = schedules.addOnce(item, "OFF", NOW.plusHours(1), ALICE);
        Schedule ofBob = schedules.addOnce(item, "OFF", NOW.plusHours(2), BOB);
        Schedule withoutUser = schedules.addOnce(item, "OFF", NOW.plusHours(3), CALLER);

        assertEquals(List.of(ofAlice, withoutUser), schedules.getAll(ALICE));
        assertEquals(List.of(ofBob, withoutUser), schedules.getAll(BOB));
        assertEquals(List.of(withoutUser), schedules.getAll(CALLER));
        assertEquals(List.of(withoutUser), schedules.getAll(ADMIN), "An administrator without full access");
    }

    @Test
    public void getAllReturnsEverythingWithFullAccess() throws ToolException {
        when(toolPermissions.hasFullAccess(ADMIN)).thenReturn(true);
        Schedule ofAlice = schedules.addOnce(item, "OFF", NOW.plusHours(1), ALICE);
        Schedule ofBob = schedules.addOnce(item, "OFF", NOW.plusHours(2), BOB);

        assertEquals(List.of(ofAlice, ofBob), schedules.getAll(ADMIN));
    }

    @Test
    public void rulesOfTheUserAreNotRemoved() {
        rules.put("other", RuleBuilder.create("other").withTags("Schedule").build());

        assertFalse(schedules.remove("other"));
        assertTrue(rules.containsKey("other"));
    }

    @Test
    public void onceIsRemovedAfterItRan() throws ToolException {
        String uid = schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER).uid();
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
        String uid = schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER).uid();

        status(uid, RuleStatus.RUNNING);
        status(uid, RuleStatus.IDLE);

        assertTrue(rules.containsKey(uid));
    }

    @Test
    public void weeklyIsKeptAfterItRan() throws ToolException {
        String uid = schedules.addWeekly(item, "ON", LocalTime.of(7, 0), List.of(DayOfWeek.FRIDAY), CALLER).uid();
        setTime(NOW.plusDays(2).withHour(7));

        status(uid, RuleStatus.RUNNING);
        status(uid, RuleStatus.IDLE);

        assertTrue(rules.containsKey(uid));
    }

    @Test
    public void missedOnceIsRemovedOnStart() throws ToolException {
        String missed = schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER).uid();
        String pending = schedules.addOnce(item, "OFF", NOW.plusHours(3), CALLER).uid();
        setTime(NOW.plusHours(1));

        new Schedules(ruleRegistry, ruleManager, toolPermissions, clock);

        assertFalse(rules.containsKey(missed));
        assertTrue(rules.containsKey(pending));
    }

    @Test
    public void missedOnceIsRemovedWhenItsRuleIsLoadedLater() throws ToolException {
        String uid = schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER).uid();
        setTime(NOW.plusHours(1));

        status(uid, RuleStatus.IDLE);

        assertFalse(rules.containsKey(uid));
    }

    @Test
    public void numberOfSchedulesOfAnOwnerIsLimited() throws ToolException {
        for (int i = 0; i < Schedules.MAX_SCHEDULES_PER_OWNER; i++) {
            schedules.addOnce(item, "OFF", NOW.plusMinutes(20), ALICE);
            schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER);
        }

        assertThrows(ToolException.class, () -> schedules.addOnce(item, "OFF", NOW.plusMinutes(20), ALICE));
        assertThrows(ToolException.class, () -> schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER));
        assertEquals(2 * Schedules.MAX_SCHEDULES_PER_OWNER, rules.size());

        schedules.addOnce(item, "OFF", NOW.plusMinutes(20), BOB);
        assertEquals(2 * Schedules.MAX_SCHEDULES_PER_OWNER + 1, rules.size());
    }

    @Test
    public void numberOfSchedulesIsLimited() throws ToolException {
        for (int i = 0; i < Schedules.MAX_SCHEDULES; i++) {
            ToolCaller owner = new ToolCaller(ToolSource.MODEL, "user" + i / Schedules.MAX_SCHEDULES_PER_OWNER,
                    Set.of(Role.USER), null);
            schedules.addOnce(item, "OFF", NOW.plusMinutes(20), owner);
        }

        ToolException e = assertThrows(ToolException.class,
                () -> schedules.addOnce(item, "OFF", NOW.plusMinutes(20), BOB));
        assertFalse(Objects.requireNonNull(e.getMessage()).matches(".*\\d.*"), e.getMessage());
        assertEquals(Schedules.MAX_SCHEDULES, rules.size());
    }

    @Test
    public void ruleWithAnotherActionIsNotASchedule() {
        when(toolPermissions.hasFullAccess(ADMIN)).thenReturn(true);
        Rule rule = otherRule("old", "0 0 7 ? * MON");

        new Schedules(ruleRegistry, ruleManager, toolPermissions, clock);
        status(rule.getUID(), RuleStatus.RUNNING);
        status(rule.getUID(), RuleStatus.IDLE);

        assertEquals(List.of(), schedules.getAll(ADMIN));
        assertFalse(schedules.remove(rule.getUID()));
        assertSame(rule, rules.get(rule.getUID()));
        verify(ruleRegistry, never()).update(any());
    }

    @Test
    public void rulesWithAnotherActionDoNotCountTowardsTheLimits() throws ToolException {
        for (int i = 0; i < Schedules.MAX_SCHEDULES; i++) {
            otherRule("old" + i, "0 0 7 ? * MON");
        }

        schedules.addOnce(item, "OFF", NOW.plusMinutes(20), CALLER);

        assertEquals(Schedules.MAX_SCHEDULES + 1, rules.size());
    }

    @Test
    public void ruleWithAnotherActionIsKeptAfterItsTime() {
        Rule rule = otherRule("old", "0 20 12 24 6 ? 2026");
        setTime(NOW.plusMinutes(20));

        status(rule.getUID(), RuleStatus.RUNNING);
        status(rule.getUID(), RuleStatus.IDLE);
        assertSame(rule, rules.get(rule.getUID()), "After its run");

        setTime(NOW.plusHours(1));
        status(rule.getUID(), RuleStatus.IDLE);
        schedules.getAll(CALLER);
        new Schedules(ruleRegistry, ruleManager, toolPermissions, clock);
        assertSame(rule, rules.get(rule.getUID()), "After its time has passed");
    }

    /**
     * Adds a rule that has the UID of a schedule, but not its action.
     */
    private Rule otherRule(String id, String cronExpression) {
        Rule rule = RuleBuilder.create(Schedules.UID_PREFIX + id).withName("Light: ON").withTags("Schedule")
                .withTriggers(ModuleBuilder.createTrigger().withId("1").withTypeUID("timer.GenericCronTrigger")
                        .withConfiguration(new Configuration(Map.of("cronExpression", cronExpression))).build())
                .withActions(ModuleBuilder.createAction().withId("2").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(new Configuration(Map.of("itemName", "Light", "command", "ON"))).build())
                .build();
        rules.put(rule.getUID(), rule);
        return rule;
    }

    private void setTime(ZonedDateTime time) {
        Instant instant = time.toInstant();
        when(clock.instant()).thenReturn(instant.plus(Duration.ofMillis(5)));
    }

    private void status(String uid, RuleStatus status) {
        schedules.receive(new RuleStatusInfoEvent("topic", "", null, new RuleStatusInfo(status), uid));
    }
}
