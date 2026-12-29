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

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingRegistry;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.i18n.ThingStatusInfoI18nLocalizationService;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ThingStatusTool} is a {@link Tool} that tells administrators which Things have a problem and why.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = Tool.class, immediate = true)
public class ThingStatusTool implements Tool {
    public static final String ID = "thing-status";

    static final int MAX_RESULTS = 50;

    private final ThingRegistry thingRegistry;
    private final ThingStatusInfoI18nLocalizationService statusLocalizationService;

    @Activate
    public ThingStatusTool(final @Reference ThingRegistry thingRegistry,
            final @Reference ThingStatusInfoI18nLocalizationService statusLocalizationService) {
        this.thingRegistry = thingRegistry;
        this.statusLocalizationService = statusLocalizationService;
    }

    @Override
    public String getUID() {
        return ID;
    }

    @Override
    public String getLabel(@Nullable Locale locale) {
        return "Thing Status";
    }

    @Override
    public String getDescription(@Nullable Locale locale) {
        return """
                Returns how many Things (the connections to devices and services) have each status, and lists Things \
                with their status and its reason. Use it to find out which devices are offline and why.
                Without inputs, it lists the Things that are enabled but not online.""";
    }

    @Override
    public ToolEffect getEffect() {
        return ToolEffect.READ;
    }

    @Override
    public @Nullable String getGroup() {
        return ToolGroupRegistry.MODEL;
    }

    @Override
    public List<ToolInput> getInputs(@Nullable Locale locale) {
        return List.of(new ToolInput("query", ToolInputType.STRING,
                "Only list Things with these words in their label, UID or location, e.g. 'hue' or 'garage'", false),
                ToolInput.choice("status", "Only list Things with this status",
                        Arrays.stream(ThingStatus.values()).map(ThingStatus::name).toList(), false));
    }

    @Override
    public String call(Map<String, Object> params, ToolContext context) throws ToolException {
        String query = params.get("query") instanceof String s ? s.trim() : "";
        String status = params.get("status") instanceof String s ? s : "";

        Map<ThingStatus, Integer> counts = new EnumMap<>(ThingStatus.class);
        thingRegistry.getAll().forEach(thing -> counts.merge(thing.getStatus(), 1, Integer::sum));
        if (counts.isEmpty()) {
            return "There are no Things.";
        }
        String summary = "All Things: " + counts.entrySet().stream()
                .map(entry -> entry.getValue() + " " + entry.getKey()).collect(Collectors.joining(", "));

        List<Thing> things = thingRegistry.stream().filter(thing -> ToolUtil.containsWords(searchText(thing), query))
                .filter(thing -> status.isEmpty() ? !query.isEmpty() || hasProblem(thing)
                        : status.equals(thing.getStatus().name()))
                .sorted(Comparator.comparing(ThingStatusTool::isBridgeOffline)
                        .thenComparing(thing -> thing.getUID().getAsString()))
                .toList();
        if (things.isEmpty()) {
            return summary + "\n" + (query.isEmpty() && status.isEmpty() ? "No Thing has a problem."
                    : "No Things found with the given filters.");
        }

        StringBuilder result = new StringBuilder(summary).append("\n");
        for (Thing thing : things.subList(0, Math.min(MAX_RESULTS, things.size()))) {
            ThingStatusInfo info = statusLocalizationService.getLocalizedThingStatusInfo(thing, context.locale());
            result.append("- ").append(thing.getUID());
            String label = thing.getLabel();
            if (label != null && !label.isBlank()) {
                result.append(" \"").append(label).append("\"");
            }
            result.append(": ").append(info.getStatus());
            if (info.getStatusDetail() != ThingStatusDetail.NONE) {
                result.append(" (").append(info.getStatusDetail()).append(")");
            }
            String description = info.getDescription();
            if (description != null && !description.isBlank()) {
                result.append(" ").append(description);
            }
            result.append("\n");
        }
        if (things.size() > MAX_RESULTS) {
            result.append("(").append(things.size() - MAX_RESULTS).append(" more, use the filters to narrow down)\n");
        }
        return result.toString().trim();
    }

    private static boolean hasProblem(Thing thing) {
        ThingStatusInfo info = thing.getStatusInfo();
        return info.getStatus() != ThingStatus.ONLINE && info.getStatusDetail() != ThingStatusDetail.DISABLED;
    }

    private static boolean isBridgeOffline(Thing thing) {
        return thing.getStatusInfo().getStatusDetail() == ThingStatusDetail.BRIDGE_OFFLINE;
    }

    private static String searchText(Thing thing) {
        return thing.getUID() + " " + thing.getLabel() + " " + thing.getLocation();
    }
}
