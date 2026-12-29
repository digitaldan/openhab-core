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

import java.io.IOException;
import java.util.Collections;
import java.util.Dictionary;
import java.util.Hashtable;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.registry.AbstractRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupProvider;
import org.openhab.core.tool.ToolGroupRegistry;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ToolGroupRegistryImpl} keeps the access of the groups in the configuration
 * {@value #CONFIGURATION_PID}. The key is the UID of a group and the value a {@link ToolAccess}.
 * If a tool has an access of its own, {@value #TOOL_SEPARATOR} and {@link Tool#getAccessName()} follow the UID.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolGroupRegistry.class, immediate = true, configurationPid = ToolGroupRegistryImpl.CONFIGURATION_PID)
public class ToolGroupRegistryImpl extends AbstractRegistry<ToolGroup, String, ToolGroupProvider>
        implements ToolGroupRegistry {

    static final String CONFIGURATION_PID = "org.openhab.assistantaccess";
    /** Starts the UID of the group for the tools of a bundle that do not name a group. */
    static final String BUNDLE_GROUP_PREFIX = "bundle.";

    /** Is not allowed in the UID of a group, so a tool and a group never have the same key. */
    static final String TOOL_SEPARATOR = "..";

    private static final Pattern VALID_UID = Pattern.compile("[a-zA-Z0-9_.-]+");

    private final Logger logger = LoggerFactory.getLogger(ToolGroupRegistryImpl.class);
    private final ConfigurationAdmin configurationAdmin;
    private final Set<String> reportedKeys = ConcurrentHashMap.newKeySet();
    private volatile Map<String, String> accessByKey = newAccessMap();

    @Activate
    public ToolGroupRegistryImpl(final @Reference ConfigurationAdmin configurationAdmin, Map<String, Object> config) {
        super(ToolGroupProvider.class);
        this.configurationAdmin = configurationAdmin;
        useAccess(config);
    }

    /**
     * Reads the stored configuration, as the one of this change may be older than the last {@link #store}.
     */
    @Modified
    protected synchronized void modified() {
        try {
            Dictionary<String, Object> properties = configurationAdmin.getConfiguration(CONFIGURATION_PID, null)
                    .getProperties();
            useAccess(properties == null ? Map.of()
                    : Collections.list(properties.keys()).stream()
                            .collect(Collectors.toMap(key -> key, properties::get)));
        } catch (IOException e) {
            logger.warn("Could not read who may use the tool groups, so the last change is not in effect", e);
        }
    }

    private void useAccess(Map<String, Object> config) {
        Map<String, String> newAccess = newAccessMap();
        config.forEach((key, value) -> newAccess.put(key, value.toString()));
        accessByKey = newAccess;
        reportedKeys.clear();
    }

    @Override
    protected void onAddElement(ToolGroup element) throws IllegalArgumentException {
        // The UID is a key in a configuration file.
        if (!VALID_UID.matcher(element.getUID()).matches() || element.getUID().contains(TOOL_SEPARATOR)) {
            throw new IllegalArgumentException("Invalid UID of a tool group: " + element.getUID());
        }
        // Groups that only differ in case would share their access.
        if (stream().anyMatch(group -> group.getUID().equalsIgnoreCase(element.getUID()))) {
            throw new IllegalArgumentException("There is already a tool group " + element.getUID());
        }
        super.onAddElement(element);
    }

    @Override
    public @Nullable ToolGroup getGroup(Tool tool) {
        String uid = tool.getGroup();
        if (uid != null) {
            return get(uid);
        }
        Bundle bundle = FrameworkUtil.getBundle(tool.getClass());
        return bundle == null ? null : new BundleToolGroup(bundle.getSymbolicName());
    }

    @Override
    public ToolAccess getAccess(ToolGroup group) {
        ToolAccess access = Objects.requireNonNullElseGet(getStoredAccess(group.getUID()), group::getDefaultAccess);
        return isPossible(group, access) ? access : off(group.getUID(), access.name());
    }

    @Override
    public @Nullable ToolAccess getToolAccess(Tool tool) {
        ToolGroup group = getGroup(tool);
        if (group == null || !hasToolAccess(group)) {
            return null;
        }
        String name = tool.getAccessName();
        return name != null ? getStoredAccess(toolKey(group.getUID(), name)) : tool.getAccess();
    }

    private @Nullable ToolAccess getStoredAccess(String key) {
        String value = accessByKey.get(key);
        if (value == null) {
            return null;
        }
        try {
            return ToolAccess.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return off(key, value);
        }
    }

    private ToolAccess off(String key, String access) {
        if (reportedKeys.add(key)) {
            logger.warn("Nobody can use the tools of '{}', as the access cannot be '{}'", key, access);
        }
        return ToolAccess.OFF;
    }

    @Override
    public void setAccess(ToolGroup group, @Nullable ToolAccess access) {
        if (access != null && !isPossible(group, access)) {
            throw new IllegalArgumentException(
                    "The tool group '" + group.getUID() + "' can only be used by administrators");
        }
        String key = group.getUID();
        store(key::equalsIgnoreCase, key, access);
    }

    @Override
    public boolean canSetToolAccess(Tool tool) {
        ToolGroup group = getGroup(tool);
        String name = tool.getAccessName();
        return group != null && name != null && hasToolAccess(group) && VALID_UID.matcher(name).matches();
    }

    @Override
    public void setToolAccess(Tool tool, @Nullable ToolAccess access) {
        ToolGroup group = getGroup(tool);
        String name = tool.getAccessName();
        if (group == null || name == null || !canSetToolAccess(tool)) {
            throw new IllegalArgumentException("The access of tool '" + tool.getUID() + "' cannot be set");
        }
        String key = toolKey(group.getUID(), name);
        store(key::equalsIgnoreCase, key, access);
    }

    @Override
    public void removeAccess(String groupUID) {
        String toolKeys = toolKey(groupUID, "").toLowerCase(Locale.ROOT);
        store(key -> key.equalsIgnoreCase(groupUID) || key.toLowerCase(Locale.ROOT).startsWith(toolKeys), groupUID,
                null);
    }

    /**
     * Stores the access under a key after removing the one of the outdated keys.
     */
    private synchronized void store(Predicate<String> outdated, String key, @Nullable ToolAccess access) {
        Map<String, String> newAccess = newAccessMap();
        newAccess.putAll(accessByKey);
        boolean changed = newAccess.keySet().removeIf(outdated);
        if (!changed && access == null) {
            return;
        }
        try {
            Configuration configuration = configurationAdmin.getConfiguration(CONFIGURATION_PID, null);
            Dictionary<String, Object> properties = Objects.requireNonNullElseGet(configuration.getProperties(),
                    Hashtable::new);
            Collections.list(properties.keys()).stream().filter(outdated).forEach(properties::remove);
            if (access != null) {
                properties.put(key, access.name());
                newAccess.put(key, access.name());
            }
            configuration.update(properties);
            // The new configuration arrives later, but the change has to be in effect when this returns.
            accessByKey = newAccess;
        } catch (IOException e) {
            throw new IllegalStateException("The access of '" + key + "' could not be stored", e);
        }
    }

    private static Map<String, String> newAccessMap() {
        // The keys of a configuration are not case-sensitive.
        return new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    }

    private static String toolKey(String groupUID, String name) {
        return groupUID + TOOL_SEPARATOR + name;
    }

    private static boolean hasToolAccess(ToolGroup group) {
        return group.hasToolAccess() && !group.isAdministratorsOnly();
    }

    private static boolean isPossible(ToolGroup group, ToolAccess access) {
        return !group.isAdministratorsOnly() || access == ToolAccess.OFF || access == ToolAccess.ADMINISTRATORS;
    }

    /**
     * The group for the tools of a bundle that do not name a group.
     */
    private record BundleToolGroup(String bundle) implements ToolGroup {

        @Override
        public String getUID() {
            return BUNDLE_GROUP_PREFIX + bundle;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return bundle;
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return "";
        }

        @Override
        public @Nullable String getSection(@Nullable Locale locale) {
            return bundle;
        }
    }
}
