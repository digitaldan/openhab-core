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

import java.time.Clock;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.Trigger;
import org.openhab.core.automation.events.RuleStatusInfoEvent;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.events.Event;
import org.openhab.core.events.EventSubscriber;
import org.openhab.core.items.Item;
import org.openhab.core.scheduler.CronAdjuster;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolPermissions;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link Schedules} keeps the commands scheduled by the {@link ScheduleCommandTool}.
 * <p>
 * Each one is a rule with the tag <code>Schedule</code>, so it is stored and run like any other rule, and is shown on
 * the schedule page of the UI. The rule of a command that is sent once is removed after its time.
 * <p>
 * A schedule belongs to the user who created it. The {@link ScheduledCommandActionHandler} only sends its command while
 * that user may still send it.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = { Schedules.class, EventSubscriber.class }, immediate = true)
public class Schedules implements EventSubscriber {

    static final String UID_PREFIX = "tool-schedule-";
    static final int MAX_SCHEDULES = 100;
    static final int MAX_SCHEDULES_PER_OWNER = 20;
    static final int MAX_COMMAND_LENGTH = 200;
    static final String COMMAND_ACTION = "tool.ScheduledCommandAction";
    static final String ITEM_NAME = "itemName";
    static final String COMMAND = "command";
    static final String OWNER = "owner";
    static final String SOURCE = "source";

    private static final String SCHEDULE_TAG = "Schedule";
    private static final String CRON_TRIGGER = "timer.GenericCronTrigger";
    private static final String CRON_EXPRESSION = "cronExpression";
    // Schedules were first stored with this action, which sends the command without a check.
    private static final String UNCHECKED_COMMAND_ACTION = "core.ItemCommandAction";
    private static final Pattern ONCE = Pattern.compile("(\\d+) (\\d+) (\\d+) (\\d+) (\\d+) \\? (\\d{4})");
    // Timers may fire slightly early.
    private static final Duration TOLERANCE = Duration.ofSeconds(1);
    // A rule that has not run yet may still be about to start.
    private static final Duration GRACE_PERIOD = Duration.ofMinutes(1);

    private final Logger logger = LoggerFactory.getLogger(Schedules.class);
    private final RuleRegistry ruleRegistry;
    private final RuleManager ruleManager;
    private final ToolPermissions toolPermissions;
    private final Clock clock;
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final Set<String> refused = ConcurrentHashMap.newKeySet();

    /**
     * A scheduled command.
     *
     * @param uid the UID of the rule
     * @param itemName the name of the item
     * @param command the command
     * @param owner the name of the user who scheduled it, or {@code null} if it was scheduled without a user
     * @param nextRun the next time the command is sent, or {@code null} if it is not sent again
     * @param once whether the command is only sent once
     * @param enabled whether the rule is enabled
     */
    record Schedule(String uid, String itemName, String command, @Nullable String owner,
            @Nullable ZonedDateTime nextRun, boolean once, boolean enabled) {
    }

    @Activate
    public Schedules(final @Reference RuleRegistry ruleRegistry, final @Reference RuleManager ruleManager,
            final @Reference ToolPermissions toolPermissions) {
        this(ruleRegistry, ruleManager, toolPermissions, Clock.systemDefaultZone());
    }

    /**
     * @param clock the clock with the time zone of the rule engine's timers
     */
    Schedules(RuleRegistry ruleRegistry, RuleManager ruleManager, ToolPermissions toolPermissions, Clock clock) {
        this.ruleRegistry = ruleRegistry;
        this.ruleManager = ruleManager;
        this.toolPermissions = toolPermissions;
        this.clock = clock;
        removeMissed();
        rules().forEach(this::replaceUncheckedAction);
    }

    /**
     * Schedules a command that is sent once.
     *
     * @param item the item
     * @param command the command, which the item must accept
     * @param time the time, with a precision of seconds
     * @param caller the caller who becomes the owner of the schedule
     * @return the schedule
     * @throws ToolException if the command could not be scheduled
     */
    Schedule addOnce(Item item, String command, ZonedDateTime time, ToolCaller caller) throws ToolException {
        LocalDateTime local = time.withZoneSameInstant(clock.getZone()).toLocalDateTime();
        return add(item, command, "%d %d %d %d %d ? %d".formatted(local.getSecond(), local.getMinute(), local.getHour(),
                local.getDayOfMonth(), local.getMonthValue(), local.getYear()), caller);
    }

    /**
     * Schedules a command that is sent every week.
     *
     * @param item the item
     * @param command the command, which the item must accept
     * @param time the time of the day
     * @param days the days
     * @param caller the caller who becomes the owner of the schedule
     * @return the schedule
     * @throws ToolException if the command could not be scheduled
     */
    Schedule addWeekly(Item item, String command, LocalTime time, Collection<DayOfWeek> days, ToolCaller caller)
            throws ToolException {
        String dayNames = days.stream().distinct().sorted()
                .map(day -> day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toUpperCase(Locale.ROOT))
                .collect(Collectors.joining(","));
        return add(item, command,
                "%d %d %d ? * %s".formatted(time.getSecond(), time.getMinute(), time.getHour(), dayNames), caller);
    }

    private synchronized Schedule add(Item item, String command, String cronExpression, ToolCaller caller)
            throws ToolException {
        if (command.length() > MAX_COMMAND_LENGTH) {
            throw new ToolException("The command must not be longer than " + MAX_COMMAND_LENGTH + " characters");
        }
        removeMissed();
        String owner = caller.user();
        List<Rule> rules = rules();
        if (rules.stream().filter(rule -> Objects.equals(owner, owner(rule))).count() >= MAX_SCHEDULES_PER_OWNER) {
            throw new ToolException(
                    "You already have " + MAX_SCHEDULES_PER_OWNER + " scheduled commands, cancel some first");
        }
        // Without a number, as the caller may not see the schedules of others.
        if (rules.size() >= MAX_SCHEDULES) {
            throw new ToolException("No more commands can be scheduled at the moment");
        }
        String label = item.getLabel();
        Map<String, Object> configuration = new HashMap<>();
        configuration.put(ITEM_NAME, item.getName());
        configuration.put(COMMAND, command);
        configuration.put(SOURCE, caller.source().name());
        if (owner != null) {
            configuration.put(OWNER, owner);
        }
        Trigger trigger = ModuleBuilder.createTrigger().withId("1").withTypeUID(CRON_TRIGGER)
                .withConfiguration(new Configuration(Map.of(CRON_EXPRESSION, cronExpression))).build();
        Action action = ModuleBuilder.createAction().withId("2").withTypeUID(COMMAND_ACTION)
                .withConfiguration(new Configuration(configuration)).build();
        Rule rule = RuleBuilder.create(UID_PREFIX + UUID.randomUUID().toString().substring(0, 8))
                .withName((label == null || label.isBlank() ? item.getName() : label) + ": " + command)
                .withDescription("Scheduled by a voice, chat or AI assistant.").withTags(SCHEDULE_TAG)
                .withTriggers(trigger).withActions(action).build();
        try {
            ruleRegistry.add(rule);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new ToolException("The command could not be scheduled: " + e.getMessage(), e);
        }
        return new Schedule(rule.getUID(), item.getName(), command, owner, nextRun(cronExpression),
                isOnce(cronExpression), true);
    }

    /**
     * Returns the scheduled commands of a caller, the next one first: those the caller scheduled and those scheduled
     * without a user, or all of them for a caller with full access.
     *
     * @param caller the caller
     * @return the schedules
     */
    List<Schedule> getAll(ToolCaller caller) {
        removeMissed();
        boolean fullAccess = toolPermissions.hasFullAccess(caller);
        return rules().stream().map(this::toSchedule).filter(Objects::nonNull).map(Objects::requireNonNull).filter(
                schedule -> fullAccess || schedule.owner() == null || Objects.equals(schedule.owner(), caller.user()))
                .sorted(Comparator.comparing(Schedule::nextRun, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Removes a scheduled command.
     *
     * @param uid the UID of its rule
     * @return whether it was removed
     */
    boolean remove(String uid) {
        return uid.startsWith(UID_PREFIX) && ruleRegistry.remove(uid) != null;
    }

    /**
     * Removes a scheduled command once its rule has finished running, as removing a rule stops its run.
     *
     * @param uid the UID of its rule
     */
    void removeAfterRun(String uid) {
        refused.add(uid);
    }

    @Override
    public Set<String> getSubscribedEventTypes() {
        return Set.of(RuleStatusInfoEvent.TYPE);
    }

    @Override
    public void receive(Event event) {
        if (!(event instanceof RuleStatusInfoEvent statusEvent) || !statusEvent.getRuleId().startsWith(UID_PREFIX)) {
            return;
        }
        String uid = statusEvent.getRuleId();
        if (statusEvent.getStatusInfo().getStatus() == RuleStatus.RUNNING) {
            running.add(uid);
            return;
        }
        boolean finished = running.remove(uid);
        boolean wasRefused = refused.remove(uid);
        Rule rule = ruleRegistry.get(uid);
        if (rule == null) {
            return;
        }
        if (wasRefused) {
            ruleRegistry.remove(uid);
        } else if (finished && isPast(rule, TOLERANCE.negated())) {
            logger.debug("Removing '{}', as its command was sent", rule.getName());
            ruleRegistry.remove(uid);
        } else if (!removeIfMissed(rule)) {
            replaceUncheckedAction(rule);
        }
    }

    private void removeMissed() {
        rules().forEach(this::removeIfMissed);
    }

    private boolean removeIfMissed(Rule rule) {
        if (!running.contains(rule.getUID()) && isPast(rule, GRACE_PERIOD)) {
            logger.info("Removing '{}', as openHAB or the rule was not active when its command was due",
                    rule.getName());
            ruleRegistry.remove(rule.getUID());
            return true;
        }
        return false;
    }

    private void replaceUncheckedAction(Rule rule) {
        List<Action> actions = rule.getActions();
        if (actions.stream().noneMatch(action -> UNCHECKED_COMMAND_ACTION.equals(action.getTypeUID()))) {
            return;
        }
        // It keeps its configuration, which has no owner, so its command is sent as for a caller without a user.
        List<Action> checked = actions.stream()
                .map(action -> UNCHECKED_COMMAND_ACTION.equals(action.getTypeUID())
                        ? ModuleBuilder.createAction(action).withTypeUID(COMMAND_ACTION).build()
                        : action)
                .toList();
        ruleRegistry.update(RuleBuilder.create(rule).withActions(checked).build());
    }

    private static @Nullable String owner(Rule rule) {
        List<Action> actions = rule.getActions();
        return !actions.isEmpty() && actions.getFirst().getConfiguration().get(OWNER) instanceof String owner ? owner
                : null;
    }

    private List<Rule> rules() {
        return ruleRegistry.stream().filter(rule -> rule.getUID().startsWith(UID_PREFIX)).toList();
    }

    private @Nullable Schedule toSchedule(Rule rule) {
        // The user may have changed the rule.
        List<Action> actions = rule.getActions();
        String cronExpression = cronExpression(rule);
        if (cronExpression == null || actions.size() != 1 || !COMMAND_ACTION.equals(actions.getFirst().getTypeUID())
                || !(actions.getFirst().getConfiguration().get(ITEM_NAME) instanceof String itemName)
                || !(actions.getFirst().getConfiguration().get(COMMAND) instanceof String command)) {
            return null;
        }
        return new Schedule(rule.getUID(), itemName, command, owner(rule), nextRun(cronExpression),
                isOnce(cronExpression), !Boolean.FALSE.equals(ruleManager.isEnabled(rule.getUID())));
    }

    private static @Nullable String cronExpression(Rule rule) {
        List<Trigger> triggers = rule.getTriggers();
        return triggers.size() == 1
                && triggers.getFirst().getConfiguration().get(CRON_EXPRESSION) instanceof String expression ? expression
                        : null;
    }

    private static boolean isOnce(String cronExpression) {
        return ONCE.matcher(cronExpression).matches();
    }

    private boolean isPast(Rule rule, Duration by) {
        String cronExpression = cronExpression(rule);
        if (cronExpression == null) {
            return false;
        }
        Matcher once = ONCE.matcher(cronExpression);
        if (!once.matches()) {
            return false;
        }
        int[] fields = new int[6];
        for (int i = 0; i < fields.length; i++) {
            fields[i] = Integer.parseInt(once.group(i + 1));
        }
        try {
            ZoneId zone = clock.getZone();
            ZonedDateTime time = LocalDateTime.of(fields[5], fields[4], fields[3], fields[2], fields[1], fields[0])
                    .atZone(zone);
            return !time.plus(by).isAfter(ZonedDateTime.now(clock));
        } catch (DateTimeException e) {
            return false;
        }
    }

    private @Nullable ZonedDateTime nextRun(String cronExpression) {
        try {
            CronAdjuster adjuster = new CronAdjuster(cronExpression);
            ZonedDateTime next = ZonedDateTime.from(adjuster.adjustInto(ZonedDateTime.now(clock).withNano(0)));
            return adjuster.isDone(next) ? null : next;
        } catch (IllegalArgumentException | DateTimeException e) {
            return null;
        }
    }
}
