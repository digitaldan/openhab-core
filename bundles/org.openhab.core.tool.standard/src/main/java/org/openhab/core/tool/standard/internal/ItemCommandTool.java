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

import static org.openhab.core.tool.standard.internal.ToolUtil.resolveAndValidateItem;
import static org.openhab.core.voice.VoiceManager.VOICE_SOURCE;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.events.AbstractEvent;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.events.ItemEventFactory;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.tool.UnrecoverableToolException;
import org.openhab.core.types.Command;
import org.openhab.core.types.TypeParser;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ItemCommandTool} is a {@link Tool} that allows to control items
 * by sending commands to them.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class ItemCommandTool implements Tool {
    public static final String ID = "item-send-command";

    private static final String TOOL_SOURCE = "org.openhab.core.tool";

    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final EventPublisher eventPublisher;

    @Activate
    public ItemCommandTool(final @Reference ItemRegistry itemRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver,
            final @Reference EventPublisher eventPublisher) {
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Send Command";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return """
                Control items via commands. Valid commands by item type:
                - Switch: ON, OFF
                - Dimmer: ON, OFF, Percent (0-100), INCREASE, DECREASE
                - Color: Dimmer commands, HSB (comma-separated Hue,Saturation,Brightness, e.g., '120,100,100')
                - Rollershutter: UP, DOWN, STOP, MOVE, Percent (0-100)
                - Player: PLAY, PAUSE, NEXT, PREVIOUS, REWIND, FASTFORWARD
                - Number: Decimals without (e.g., '21', '23.5') or with unit (e.g., '21 °C')
                - String: Text
                - DateTime: ISO 8601 (e.g., '2026-06-24T23:49:09+02:00')
                - Location: Latitude,longitude[,altitude] (e.g., '52.520008,13.404954')
                - Contact, Image, Call: REFRESH
                """;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(new ToolInput("itemName", ToolInputType.STRING, "Item name", true),
                new ToolInput("command", ToolInputType.STRING,
                        "Command to send. Must match the item type, e.g., ON/OFF for Switch, etc.", true));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        Object commandObj = params.get("command");

        ToolUtil.ItemAndPermission itemAndPermission = resolveAndValidateItem(itemRegistry, itemPermissionResolver,
                params);
        Item item = itemAndPermission.item();
        ItemPermission permission = itemAndPermission.permission();

        if (!(commandObj instanceof String commandString)) {
            throw new ToolException("Missing or invalid required parameter 'command'");
        }

        if (permission == ItemPermission.READ_ONLY) {
            throw new UnrecoverableToolException("Item is read-only: " + item.getName());
        }

        Command command = TypeParser.parseCommand(item.getAcceptedCommandTypes(), commandString);
        if (command == null) {
            throw new ToolException(
                    "Failed to parse command '" + commandString + "' for item '" + item.getName() + "'");
        }

        eventPublisher
                .post(ItemEventFactory.createCommandEvent(item.getName(), command, eventSource(context.caller())));

        return "Successfully sent command '" + commandString + "' to item '" + item.getName() + "'.";
    }

    /**
     * Returns the event source for a caller. Voice callers keep the voice source that rules may already check for.
     */
    private static String eventSource(ToolCaller caller) {
        return switch (caller.source()) {
            case MODEL, SENTENCE -> VOICE_SOURCE;
            case MCP, RULE -> AbstractEvent.buildSource(TOOL_SOURCE, caller.user());
        };
    }
}
