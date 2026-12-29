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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.openhab.core.auth.GenericUser;
import org.openhab.core.auth.Role;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.RuleStatusInfo;
import org.openhab.core.automation.events.RuleStatusInfoEvent;
import org.openhab.core.automation.handler.ActionHandler;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.ItemNotFoundException;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.events.ItemCommandEvent;
import org.openhab.core.library.items.StringItem;
import org.openhab.core.library.items.SwitchItem;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolPermissions;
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
    private static final ToolContext ALICE = ToolContext
            .of(new ToolCaller(ToolSource.MODEL, "alice", Set.of(Role.USER), null), Locale.ENGLISH);
    private static final ToolContext BOB = ToolContext
            .of(new ToolCaller(ToolSource.MODEL, "bob", Set.of(Role.USER), null), Locale.ENGLISH);
    private static final ToolContext ADMIN = ToolContext
            .of(new ToolCaller(ToolSource.MODEL, "admin", Set.of(Role.ADMIN), null), Locale.ENGLISH);
    private static final Map<String, Object> WEEKLY = Map.of("itemName", "Light", "command", "ON", "time", "07:00",
            "days", List.of("MONDAY"));

    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final ItemRegistry itemRegistry = mock(ItemRegistry.class);
    private final ItemPermissionResolver itemPermissionResolver = mock(ItemPermissionResolver.class);
    private final ToolPermissions toolPermissions = mock(ToolPermissions.class);
    private final UserRegistry userRegistry = mock(UserRegistry.class);
    private final EventPublisher eventPublisher = mock(EventPublisher.class);
    private final TimeZoneProvider timeZoneProvider = mock(TimeZoneProvider.class);
    private final SwitchItem item = new SwitchItem("Light");
    private final Map<String, Set<String>> users = new HashMap<>(
            Map.of("alice", Set.of(Role.USER), "bob", Set.of(Role.USER), "admin", Set.of(Role.ADMIN)));

    // The settings the permissions are answered from, as ToolPermissionsImpl and ItemPermissionResolverImpl do.
    private boolean unsharedItemsForAdministrators;
    private boolean implicitUserRole = true;
    private ItemPermission itemPermission = ItemPermission.READ_WRITE;

    private @NonNullByDefault({}) ScheduleModuleHandlerFactory handlerFactory;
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
        when(toolPermissions.hasAccess(any())).thenAnswer(invocation -> hasAccess(invocation.getArgument(0)));
        when(toolPermissions.check(any(), any()))
                .thenAnswer(invocation -> hasAccess(invocation.getArgument(1)) ? ToolPermissions.Decision.ALLOW
                        : ToolPermissions.Decision.DENY);
        when(itemPermissionResolver.getPermission(any(), any())).thenAnswer(invocation -> {
            ToolCaller caller = invocation.getArgument(1);
            if (!hasAccess(caller)) {
                return ItemPermission.NO_ACCESS;
            }
            return unsharedItemsForAdministrators && caller.isAdmin() ? ItemPermission.READ_WRITE : itemPermission;
        });
        when(itemPermissionResolver.isAccessible(any(), any())).thenCallRealMethod();
        when(userRegistry.get(any())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            Set<String> roles = users.get(name);
            return roles == null ? null : new GenericUser(name, roles);
        });
        when(timeZoneProvider.getTimeZone()).thenReturn(ZoneId.systemDefault());

        RuleManager ruleManager = mock(RuleManager.class);
        when(ruleManager.isEnabled(any())).thenReturn(true);
        schedules = new Schedules(ruleRegistry, ruleManager);
        commandTool = new ScheduleCommandTool(itemRegistry, itemPermissionResolver, timeZoneProvider, schedules);
        handlerFactory = new ScheduleModuleHandlerFactory(commandTool, schedules, toolPermissions, itemRegistry,
                itemPermissionResolver, userRegistry, eventPublisher);
        listTool = new ScheduleListTool(itemRegistry, itemPermissionResolver, timeZoneProvider, schedules);
        cancelTool = new ScheduleCancelTool(itemRegistry, itemPermissionResolver, schedules);
    }

    @Test
    public void toolsBelongToTheSchedules() {
        assertEquals(ToolGroupRegistry.SCHEDULES, commandTool.getGroup());
        assertEquals(ToolGroupRegistry.SCHEDULES, listTool.getGroup());
        assertEquals(ToolGroupRegistry.SCHEDULES, cancelTool.getGroup());
    }

    @ParameterizedTest
    @ValueSource(strings = { "PT20M", "+PT20M" })
    public void delaySchedulesOnce(String time) throws ToolException {
        ZonedDateTime expected = ZonedDateTime.now().plusMinutes(20);

        String result = commandTool.call(Map.of("itemName", "Light", "command", "OFF", "time", time), CONTEXT);

        Schedule schedule = schedules.getAll(CONTEXT.caller()).getFirst();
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

        Schedule schedule = schedules.getAll(CONTEXT.caller()).getFirst();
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

        assertNear(expected, schedules.getAll(CONTEXT.caller()).getFirst());
    }

    @Test
    public void daysRepeatTheCommand() throws ToolException {
        String result = commandTool.call(
                Map.of("itemName", "Light", "command", "ON", "time", "07:00", "days", List.of("SATURDAY", "MONDAY")),
                CONTEXT);

        Schedule schedule = schedules.getAll(CONTEXT.caller()).getFirst();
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
        Schedule schedule = schedules.addOnce(item, "OFF", ZonedDateTime.now().plusHours(1), CONTEXT.caller());

        String result = listTool.call(Map.of(), CONTEXT);
        assertTrue(result.startsWith("- " + schedule.uid() + ": 'OFF' to Light, once at "), result);

        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        assertEquals("No commands are scheduled.", listTool.call(Map.of(), CONTEXT));
    }

    @Test
    public void cancelRemovesTheSchedule() throws ToolException {
        Schedule schedule = schedules.addOnce(item, "OFF", ZonedDateTime.now().plusHours(1), CONTEXT.caller());

        assertEquals("Cancelled command 'OFF' for item 'Light'.",
                cancelTool.call(Map.of("id", schedule.uid()), CONTEXT));
        assertTrue(rules.isEmpty());
        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", schedule.uid()), CONTEXT));
    }

    @Test
    public void cancelNeedsWriteAccess() throws ToolException {
        Schedule schedule = schedules.addOnce(item, "OFF", ZonedDateTime.now().plusHours(1), CONTEXT.caller());
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);

        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", schedule.uid()), CONTEXT));
        assertEquals(1, rules.size());
    }

    @Test
    public void scheduleIsSentWhileItsUserMaySendIt() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        String uid = rules.keySet().iterator().next();

        run(uid);
        run(uid);

        ArgumentCaptor<ItemCommandEvent> sent = ArgumentCaptor.forClass(ItemCommandEvent.class);
        verify(eventPublisher, times(2)).post(sent.capture());
        assertEquals("Light", sent.getValue().getItemName());
        assertEquals(OnOffType.ON, sent.getValue().getItemCommand());
        assertTrue(rules.containsKey(uid));
    }

    @Test
    public void scheduleIsRemovedAfterItsUserWasDeleted() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        users.remove("alice");

        assertNotSentAndRemoved();
    }

    @Test
    public void scheduleIsKeptWhileItsUserHasNoRole() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        users.put("alice", Set.of());

        assertNotSentAndKept();
    }

    @ParameterizedTest
    @EnumSource(value = ItemPermission.class, names = { "NO_ACCESS", "READ_ONLY" })
    public void scheduleIsKeptWhileItsItemIsHiddenOrReadOnly(ItemPermission permission) throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        itemPermission = permission;

        assertNotSentAndKept();
    }

    @Test
    public void scheduleIsKeptWhileUnsharedItemsAreSwitchedOff() throws ToolException {
        unsharedItemsForAdministrators = true;
        itemPermission = ItemPermission.NO_ACCESS;
        commandTool.call(WEEKLY, ADMIN);
        String uid = rules.keySet().iterator().next();
        run(uid);
        verify(eventPublisher).post(any());
        assertTrue(rules.containsKey(uid));

        unsharedItemsForAdministrators = false;

        clearInvocations(eventPublisher);
        assertNotSentAndKept();
    }

    @Test
    public void scheduleIsSentAgainOnceItsUserMayUseTheToolAgain() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        when(toolPermissions.check(commandTool, ALICE.caller())).thenReturn(ToolPermissions.Decision.DENY);

        assertNotSentAndKept();

        when(toolPermissions.check(commandTool, ALICE.caller())).thenReturn(ToolPermissions.Decision.ALLOW);
        run(rules.keySet().iterator().next());
        verify(eventPublisher).post(any());
    }

    @Test
    public void onceIsRemovedWhenItsUserMayNotUseTheTool() throws ToolException {
        schedules.addOnce(item, "OFF", ZonedDateTime.now(), ALICE.caller());
        when(toolPermissions.check(commandTool, ALICE.caller())).thenReturn(ToolPermissions.Decision.DENY);

        assertNotSentAndRemoved();
    }

    @Test
    public void scheduleIsKeptWhileItsItemIsMissing() throws ToolException, ItemNotFoundException {
        commandTool.call(WEEKLY, ALICE);
        String uid = rules.keySet().iterator().next();
        when(itemRegistry.getItem("Light")).thenThrow(new ItemNotFoundException("Light"));

        run(uid);

        verify(eventPublisher, never()).post(any(ItemCommandEvent.class));
        assertTrue(rules.containsKey(uid));
    }

    @Test
    public void onceIsRemovedWhenItsItemIsMissing() throws ToolException, ItemNotFoundException {
        String uid = schedules.addOnce(item, "OFF", ZonedDateTime.now(), ALICE.caller()).uid();
        when(itemRegistry.getItem("Light")).thenThrow(new ItemNotFoundException("Light"));

        run(uid);

        verify(eventPublisher, never()).post(any());
        assertTrue(rules.isEmpty(), "It cannot run again");
    }

    @Test
    public void scheduleWithoutAUserFollowsTheImplicitUserRole() throws ToolException {
        commandTool.call(WEEKLY, CONTEXT);
        String uid = rules.keySet().iterator().next();
        run(uid);
        verify(eventPublisher).post(any());

        implicitUserRole = false;

        clearInvocations(eventPublisher);
        assertNotSentAndKept();
    }

    @Test
    public void scheduleWithoutAUserIsNotSentAsAnAdministrator() throws ToolException {
        unsharedItemsForAdministrators = true;
        itemPermission = ItemPermission.NO_ACCESS;
        ToolContext console = ToolContext.of(new ToolCaller(ToolSource.MODEL, null, Set.of(Role.ADMIN), null),
                Locale.ENGLISH);
        commandTool.call(WEEKLY, console);

        assertNotSentAndKept();
    }

    @Test
    public void ruleWithAnotherActionIsNotListedOrCancelled() throws ToolException {
        Rule rule = RuleBuilder.create(Schedules.UID_PREFIX + "old").withName("Light: ON").withTags("Schedule")
                .withTriggers(ModuleBuilder.createTrigger().withId("1").withTypeUID("timer.GenericCronTrigger")
                        .withConfiguration(new Configuration(Map.of("cronExpression", "0 0 7 ? * MON"))).build())
                .withActions(ModuleBuilder.createAction().withId("2").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(new Configuration(Map.of("itemName", "Light", "command", "ON"))).build())
                .build();
        rules.put(rule.getUID(), rule);

        assertEquals("No commands are scheduled.", listTool.call(Map.of(), ADMIN));
        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", rule.getUID()), ADMIN));
        assertSame(rule, rules.get(rule.getUID()));
    }

    @Test
    public void schedulesOfOtherUsersAreNotListed() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        String uid = rules.keySet().iterator().next();

        assertTrue(listTool.call(Map.of(), ALICE).startsWith("- " + uid + ": 'ON' to Light, repeated, next at "));
        assertEquals("No commands are scheduled.", listTool.call(Map.of(), BOB));
        assertEquals("No commands are scheduled.", listTool.call(Map.of(), CONTEXT));
        assertTrue(listTool.call(Map.of(), ADMIN).startsWith("- " + uid + ": 'ON' to Light, repeated, next at "));
    }

    @Test
    public void schedulesOfOtherUsersAreNotCancelled() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        String uid = rules.keySet().iterator().next();

        ToolException missing = assertThrows(ToolException.class,
                () -> cancelTool.call(Map.of("id", Schedules.UID_PREFIX + "missing"), BOB));
        ToolException hidden = assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", uid), BOB));
        assertEquals(missing.getClass(), hidden.getClass());
        assertEquals(Objects.requireNonNull(missing.getMessage()).replace(Schedules.UID_PREFIX + "missing", uid),
                hidden.getMessage());
        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", uid), CONTEXT));
        assertEquals(1, rules.size());

        assertEquals("Cancelled command 'ON' for item 'Light'.", cancelTool.call(Map.of("id", uid), ALICE));
        assertTrue(rules.isEmpty());
    }

    @Test
    public void administratorCancelsSchedulesOfOtherUsers() throws ToolException {
        commandTool.call(WEEKLY, ALICE);

        cancelTool.call(Map.of("id", rules.keySet().iterator().next()), ADMIN);

        assertTrue(rules.isEmpty());
    }

    @Test
    public void schedulesWithoutAUserAreSharedByThoseWhoMayCommandTheItem() throws ToolException {
        commandTool.call(WEEKLY, CONTEXT);
        String uid = rules.keySet().iterator().next();

        assertTrue(listTool.call(Map.of(), ALICE).startsWith("- " + uid + ": "));
        assertEquals("Cancelled command 'ON' for item 'Light'.", cancelTool.call(Map.of("id", uid), BOB));
    }

    @Test
    public void scheduleWithoutAUserIsNotSharedWithThoseWhoMayNotCommandTheItem() throws ToolException {
        commandTool.call(WEEKLY, CONTEXT);
        String uid = rules.keySet().iterator().next();

        itemPermission = ItemPermission.READ_ONLY;
        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", uid), ALICE));

        itemPermission = ItemPermission.NO_ACCESS;
        assertEquals("No commands are scheduled.", listTool.call(Map.of(), ALICE));
        assertThrows(ToolException.class, () -> cancelTool.call(Map.of("id", uid), ALICE));
        assertEquals(1, rules.size());
    }

    @Test
    public void ownerListsSchedulesOfAHiddenItemLikeThoseOfAMissingOne() throws ToolException {
        item.setLabel("Kitchen Light");
        commandTool.call(WEEKLY, ALICE);
        String uid = rules.keySet().iterator().next();
        assertTrue(listTool.call(Map.of(), ALICE)
                .startsWith("- " + uid + ": 'ON' to Light \"Kitchen Light\", repeated, next at "));

        itemPermission = ItemPermission.NO_ACCESS;
        String hidden = listTool.call(Map.of(), ALICE);
        assertTrue(hidden.startsWith("- " + uid + ": 'ON' to Light, repeated, next at "), hidden);

        itemPermission = ItemPermission.READ_WRITE;
        when(itemRegistry.get("Light")).thenReturn(null);
        assertEquals(hidden, listTool.call(Map.of(), ALICE));
    }

    @ParameterizedTest
    @EnumSource(value = ItemPermission.class, names = { "NO_ACCESS", "READ_ONLY" })
    public void ownerCancelsScheduleOfAnItemHiddenOrMadeReadOnly(ItemPermission permission) throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        itemPermission = permission;

        assertEquals("Cancelled command 'ON' for item 'Light'.",
                cancelTool.call(Map.of("id", rules.keySet().iterator().next()), ALICE));
        assertTrue(rules.isEmpty());
    }

    @Test
    public void ownerCancelsScheduleOfAMissingItem() throws ToolException {
        commandTool.call(WEEKLY, ALICE);
        when(itemRegistry.get("Light")).thenReturn(null);

        assertEquals("Cancelled command 'ON' for item 'Light'.",
                cancelTool.call(Map.of("id", rules.keySet().iterator().next()), ALICE));
        assertTrue(rules.isEmpty());
    }

    @Test
    public void longCommandsAreRejected() throws ItemNotFoundException {
        StringItem text = new StringItem("Text");
        when(itemRegistry.getItem("Text")).thenReturn(text);

        assertThrows(ToolException.class, () -> commandTool.call(
                Map.of("itemName", "Text", "command", "x".repeat(Schedules.MAX_COMMAND_LENGTH + 1), "time", "PT5M"),
                CONTEXT));
        assertTrue(rules.isEmpty());
    }

    private boolean hasAccess(ToolCaller caller) {
        return caller.isAdmin() || caller.roles().contains(Role.USER) || (caller.user() == null && implicitUserRole);
    }

    /**
     * Runs the rule of a schedule as the rule engine does.
     */
    private void run(String uid) {
        Rule rule = Objects.requireNonNull(rules.get(uid));
        Action action = rule.getActions().getFirst();
        ActionHandler handler = (ActionHandler) Objects.requireNonNull(handlerFactory.getHandler(action, uid));
        status(uid, RuleStatus.RUNNING);
        handler.execute(Map.of());
        assertSame(rule, rules.get(uid), "A rule is not removed while it runs");
        status(uid, RuleStatus.IDLE);
        handlerFactory.ungetHandler(action, uid, handler);
    }

    private void status(String uid, RuleStatus status) {
        schedules.receive(new RuleStatusInfoEvent("topic", "", null, new RuleStatusInfo(status), uid));
    }

    private void assertNotSentAndKept() {
        String uid = rules.keySet().iterator().next();
        run(uid);

        verify(eventPublisher, never()).post(any());
        assertTrue(rules.containsKey(uid));
    }

    private void assertNotSentAndRemoved() {
        run(rules.keySet().iterator().next());

        verify(eventPublisher, never()).post(any());
        assertTrue(rules.isEmpty());
    }

    private static void assertNear(ZonedDateTime expected, Schedule schedule) {
        ZonedDateTime nextRun = schedule.nextRun();
        assertNotNull(nextRun);
        assertTrue(Duration.between(expected, nextRun).abs().toSeconds() < 30, expected + " <> " + nextRun);
    }
}
