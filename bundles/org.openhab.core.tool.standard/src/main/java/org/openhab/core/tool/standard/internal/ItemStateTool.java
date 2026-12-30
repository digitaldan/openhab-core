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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.GroupItem;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.types.State;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ItemStateTool} is a {@link Tool} that allows to get the states of items.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class ItemStateTool implements Tool {
    public static final String ID = "item-get-state";

    private final ItemRegistry itemRegistry;
    private final ItemPermissionResolver itemPermissionResolver;
    private final TimeZoneProvider timeZoneProvider;

    @Activate
    public ItemStateTool(final @Reference ItemRegistry itemRegistry,
            final @Reference ItemPermissionResolver itemPermissionResolver,
            final @Reference TimeZoneProvider timeZoneProvider) {
        this.itemRegistry = itemRegistry;
        this.itemPermissionResolver = itemPermissionResolver;
        this.timeZoneProvider = timeZoneProvider;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Get State";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return """
                Returns the current state of Item(s).
                Item states can be retrieved by:
                - Item name(s)
                - Group name: returns members' states
                Optionally, returned Item states can be filtered by a specified state.
                """;
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.ITEMS;
    }

    @Override
    public ToolEffect getEffect() {
        return ToolEffect.READ;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(new ToolInput("itemNames", ToolInputType.STRING, "Comma-separated list of Item names", false),
                new ToolInput("groupName", ToolInputType.STRING, "Name of Group Item whose members to return", false),
                new ToolInput("stateFilter", ToolInputType.STRING,
                        "Filter returned Items by this state, e.g. \"ON\", \"OPEN\"", false));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        ToolCaller caller = context.caller();
        Object itemNamesObj = params.get("itemNames");
        Object groupNameObj = params.get("groupName");
        if (!(itemNamesObj instanceof String) && !(groupNameObj instanceof String)) {
            throw new ToolException("Parameter 'itemNames' or 'groupName' must be specified.");
        }
        if (itemNamesObj instanceof String && groupNameObj instanceof String) {
            throw new ToolException("Either parameter 'itemNames' or 'groupName' must be specified, but not both.");
        }

        String stateFilter = null;
        if (params.get("stateFilter") instanceof String stateFilterStr) {
            stateFilter = stateFilterStr;
        }

        List<Item> items = new ArrayList<>();

        if (itemNamesObj instanceof String itemNamesStr) {
            Set<String> itemNames = Arrays.stream(itemNamesStr.split(",")) //
                    .map(String::trim) //
                    .map(ToolUtil::removeDotPrefix) //
                    .collect(Collectors.toCollection(LinkedHashSet::new)); // Use LinkedHashSet to retain order
            for (String itemName : itemNames) {
                items.add(
                        ToolUtil.resolveAndValidateItem(itemRegistry, itemPermissionResolver, itemName, caller).item());
            }
        } else if (groupNameObj instanceof String groupNameStr) {
            Item group = ToolUtil.resolveAndValidateItem(itemRegistry, itemPermissionResolver, groupNameStr, caller)
                    .item();
            if (!(group instanceof GroupItem groupItem)) {
                throw new ToolException("Parameter 'groupName' must name a Group Item.");
            }
            items.addAll(groupItem.getMembers().stream()
                    .filter(member -> itemPermissionResolver.isAccessible(member, caller)).toList());
        }

        if (items.isEmpty()) {
            throw new ToolException("No items found.");
        }

        // the caller already knows the name of a single requested Item, whereas it needs the names of Group members
        boolean stateOnly = itemNamesObj instanceof String && items.size() == 1;

        StringBuilder sb = new StringBuilder();
        for (Item item : items) {
            State state = item.getState();
            if (stateFilter != null && !stateFilter.equals(state.toString())) {
                continue;
            }
            String formattedState = ToolUtil.formatItemState(item, state, context.locale(),
                    timeZoneProvider.getTimeZone());
            if (stateOnly) {
                return formattedState;
            }
            // escape line breaks, so a multi-line state cannot be mistaken for the state of another Item
            sb.append(item.getName()).append(": ").append(formattedState.replaceAll("\\R", "\\\\n")).append("\n");
        }

        return sb.toString();
    }
}
