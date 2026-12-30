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

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link DateTimeTool} is a {@link Tool} that returns the current system date and time.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class DateTimeTool implements Tool {
    public static final String ID = "get-date-time";

    private final TimeZoneProvider timeZoneProvider;

    @Activate
    public DateTimeTool(final @Reference TimeZoneProvider timeZoneProvider) {
        this.timeZoneProvider = timeZoneProvider;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Date & Time";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return "Returns current date & time.";
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.GENERAL;
    }

    @Override
    public ToolEffect getEffect() {
        return ToolEffect.READ;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of();
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        @Nullable
        Locale locale = context.locale();
        ZonedDateTime now = ZonedDateTime.now(timeZoneProvider.getTimeZone());

        return ToolUtil.formatTimestamp(now, locale);
    }
}
