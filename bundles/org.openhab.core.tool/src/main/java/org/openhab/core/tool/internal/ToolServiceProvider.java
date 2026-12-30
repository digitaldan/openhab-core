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
package org.openhab.core.tool.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolProvider;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;

/**
 * The {@link ToolServiceProvider} provides the {@link Tool}s registered as OSGi services to the
 * {@link org.openhab.core.tool.ToolRegistry}.
 * <p>
 * If several services have the same UID, the one with the highest service ranking is provided, so a newer version of
 * a tool can replace an older one. When it goes away, the next one takes its place.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolProvider.class, immediate = true)
public class ToolServiceProvider extends AbstractProvider<Tool> implements ToolProvider {

    private static final Comparator<RankedTool> HIGHEST_RANKING_FIRST = Comparator.comparingInt(RankedTool::ranking)
            .reversed().thenComparingLong(RankedTool::serviceId);

    private final Map<String, List<RankedTool>> services = new HashMap<>();
    private final Map<String, Tool> tools = new ConcurrentHashMap<>();

    @Reference(cardinality = ReferenceCardinality.MULTIPLE, policy = ReferencePolicy.DYNAMIC)
    protected void addTool(Tool tool, Map<String, Object> properties) {
        String uid = tool.getUID();
        int ranking = properties.get(Constants.SERVICE_RANKING) instanceof Integer value ? value : 0;
        // Bind and unbind can run at the same time, so changes and their notifications for a UID are serialized
        synchronized (services) {
            List<RankedTool> ranked = services.computeIfAbsent(uid, key -> new ArrayList<>());
            ranked.add(new RankedTool(tool, ranking, serviceId(properties)));
            ranked.sort(HIGHEST_RANKING_FIRST);
            provide(uid, ranked.getFirst().tool());
        }
    }

    protected void removeTool(Tool tool, Map<String, Object> properties) {
        String uid = tool.getUID();
        long serviceId = serviceId(properties);
        synchronized (services) {
            List<RankedTool> ranked = services.get(uid);
            if (ranked == null || !ranked.removeIf(entry -> entry.serviceId() == serviceId)) {
                return;
            }
            if (!ranked.isEmpty()) {
                provide(uid, ranked.getFirst().tool());
                return;
            }
            services.remove(uid);
            Tool removed = tools.remove(uid);
            if (removed != null) {
                notifyListenersAboutRemovedElement(removed);
            }
        }
    }

    private void provide(String uid, Tool tool) {
        Tool oldTool = tools.put(uid, tool);
        if (oldTool == null) {
            notifyListenersAboutAddedElement(tool);
        } else if (!oldTool.equals(tool)) {
            notifyListenersAboutUpdatedElement(oldTool, tool);
        }
    }

    private static long serviceId(Map<String, Object> properties) {
        return properties.get(Constants.SERVICE_ID) instanceof Long value ? value : Long.MAX_VALUE;
    }

    @Override
    public Collection<Tool> getAll() {
        return List.copyOf(tools.values());
    }

    private record RankedTool(Tool tool, int ranking, long serviceId) {
    }
}
