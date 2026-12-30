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

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.openhab.core.voice.security.ItemPermissionResolver;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ItemStateTool} is a {@link Tool} that allows to get the state of an item.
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
        return "Returns current state of Item.";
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
        return List.of(new ToolInput("itemName", ToolInputType.STRING, "Item name", true));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        @Nullable
        Locale locale = context.locale();
        Item item = ToolUtil.resolveAndValidateItem(itemRegistry, itemPermissionResolver, params, context.caller())
                .item();

        return ToolUtil.formatItemState(item, locale, timeZoneProvider.getTimeZone());
    }
}
