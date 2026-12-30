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

import java.util.Map;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.auth.User;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.handler.BaseActionModuleHandler;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.items.ItemNotFoundException;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.events.ItemCommandEvent;
import org.openhab.core.items.events.ItemEventFactory;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ScheduledCommandActionHandler} sends the command of a schedule kept by the {@link Schedules}.
 * <p>
 * Each time, it checks the command as the {@link ScheduleCommandTool} did when it was scheduled, for the owner of the
 * schedule with the roles the user has now. Nothing is sent while the owner may not send the command or the Item does
 * not exist: a repeating schedule is kept for its next time, one that is sent once is removed by the {@link Schedules}
 * like after any other run. The schedule of a user that was deleted is removed.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
class ScheduledCommandActionHandler extends BaseActionModuleHandler {

    private final Logger logger = LoggerFactory.getLogger(ScheduledCommandActionHandler.class);
    private final String ruleUID;
    private final Tool tool;
    private final Schedules schedules;
    private final ToolPermissions toolPermissions;
    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final UserRegistry userRegistry;
    private final EventPublisher eventPublisher;

    /**
     * @param tool the tool the owner of a schedule must be allowed to use
     */
    ScheduledCommandActionHandler(Action module, String ruleUID, Tool tool, Schedules schedules,
            ToolPermissions toolPermissions, ItemRegistry itemRegistry, ItemPermissionResolver itemPermissionResolver,
            UserRegistry userRegistry, EventPublisher eventPublisher) {
        super(module);
        this.ruleUID = ruleUID;
        this.tool = tool;
        this.schedules = schedules;
        this.toolPermissions = toolPermissions;
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.userRegistry = userRegistry;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public @Nullable Map<String, @Nullable Object> execute(Map<String, Object> inputs) {
        Configuration configuration = module.getConfiguration();
        String itemName = String.valueOf(configuration.get(Schedules.ITEM_NAME));
        try {
            itemRegistry.getItem(itemName);
        } catch (ItemNotFoundException e) {
            // A repeating schedule is kept, as an item can be missing for a moment, for example while its file is
            // loaded again. One that is sent once cannot run again and is removed after this run.
            logger.debug("Not sending the command of schedule '{}', as item '{}' does not exist", ruleUID, itemName);
            return null;
        }
        ToolCaller caller = caller(configuration);
        ItemCommandEvent command = allowedCommand(itemName, String.valueOf(configuration.get(Schedules.COMMAND)),
                caller);
        if (command != null) {
            eventPublisher.post(command);
            return null;
        }
        String user = caller.user();
        if (user != null && userRegistry.get(user) == null) {
            logger.info("Removing schedule '{}', as its user '{}' does not exist any more", ruleUID, user);
            schedules.removeAfterRun(ruleUID);
        } else {
            logger.info("Not sending the command of schedule '{}', as {} may not send it to item '{}'", ruleUID,
                    user == null ? "a caller without a user" : "user '" + user + "'", itemName);
        }
        return null;
    }

    private @Nullable ItemCommandEvent allowedCommand(String itemName, String command, ToolCaller caller) {
        if (toolPermissions.check(tool, caller) != ToolPermissions.Decision.ALLOW) {
            return null;
        }
        Map<String, Object> params = Map.of("itemName", itemName, "command", command);
        try {
            ToolUtil.ItemAndPermission item = ToolUtil.resolveAndValidateItem(itemRegistry, itemPermissionResolver,
                    params, caller);
            return ItemEventFactory.createCommandEvent(item.item().getName(), ToolUtil.parseCommand(item, params));
        } catch (ToolException e) {
            return null;
        }
    }

    private ToolCaller caller(Configuration configuration) {
        ToolSource source = source(configuration.get(Schedules.SOURCE));
        if (!(configuration.get(Schedules.OWNER) instanceof String owner)) {
            return ToolCaller.anonymous(source, null);
        }
        return new ToolCaller(source, owner, getRoles(owner), null);
    }

    @SuppressWarnings("null") // the roles can be missing in a users file edited by hand
    private Set<String> getRoles(String username) {
        User user = userRegistry.get(username);
        return user != null && user.getRoles() != null ? user.getRoles() : Set.of();
    }

    private static ToolSource source(@Nullable Object name) {
        for (ToolSource source : ToolSource.values()) {
            if (source.name().equals(name)) {
                return source;
            }
        }
        // The source that is allowed the least.
        return ToolSource.MODEL;
    }
}
