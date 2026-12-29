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
package org.openhab.core.automation.internal.tool;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.common.registry.Provider;
import org.openhab.core.common.registry.ProviderChangeListener;
import org.openhab.core.i18n.TranslationProvider;
import org.openhab.core.thing.ManagedThingProvider;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingRegistry;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupProvider;
import org.openhab.core.tool.ToolGroupRegistry;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ThingActionToolGroupProvider} provides a {@link ToolGroup} for the actions of each Thing. The
 * {@link ThingActionToolProvider} adds and removes the groups together with the tools.
 * <p>
 * The access of a group is kept while its Thing has no actions, for example while its add-on is updated. It is removed
 * when the Thing is deleted. A Thing from a file keeps it, as its file is also removed and added again when it is
 * loaded.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = { ToolGroupProvider.class, ThingActionToolGroupProvider.class })
public class ThingActionToolGroupProvider extends AbstractProvider<ToolGroup>
        implements ToolGroupProvider, ProviderChangeListener<Thing> {

    private static final String UID_PREFIX = "thing-actions.";

    private final TranslationProvider translationProvider;
    private final ThingRegistry thingRegistry;
    private final ManagedThingProvider managedThingProvider;
    private final ToolGroupRegistry toolGroupRegistry;
    private final Map<ThingUID, ToolGroup> groups = new ConcurrentHashMap<>();

    @Activate
    public ThingActionToolGroupProvider(final @Reference TranslationProvider translationProvider,
            final @Reference ThingRegistry thingRegistry, final @Reference ManagedThingProvider managedThingProvider,
            final @Reference ToolGroupRegistry toolGroupRegistry) {
        this.translationProvider = translationProvider;
        this.thingRegistry = thingRegistry;
        this.managedThingProvider = managedThingProvider;
        this.toolGroupRegistry = toolGroupRegistry;
        managedThingProvider.addProviderChangeListener(this);
    }

    @Deactivate
    protected void deactivate() {
        managedThingProvider.removeProviderChangeListener(this);
    }

    /**
     * Returns the UID of the group for the actions of a Thing.
     */
    static String uid(ThingUID thingUID) {
        // The keys of a configuration are not case-sensitive but Thing UIDs are, so capital letters are marked with _
        // and _ is doubled. The segments of a Thing UID cannot contain a dot.
        return UID_PREFIX + thingUID.getAsString().replace("_", "__").replaceAll("[A-Z]", "_$0").replace(':', '.');
    }

    @Override
    public Collection<ToolGroup> getAll() {
        return List.copyOf(groups.values());
    }

    void add(ThingUID thingUID) {
        ToolGroup group = new ThingToolGroup(thingUID);
        if (groups.putIfAbsent(thingUID, group) == null) {
            notifyListenersAboutAddedElement(group);
        }
    }

    void remove(ThingUID thingUID) {
        ToolGroup group = groups.remove(thingUID);
        if (group != null) {
            notifyListenersAboutRemovedElement(group);
        }
    }

    @Override
    public void added(Provider<Thing> provider, Thing thing) {
        // An earlier Thing with the same UID may have been deleted while this component was not active.
        toolGroupRegistry.removeAccess(uid(thing.getUID()));
    }

    @Override
    public void removed(Provider<Thing> provider, Thing thing) {
        toolGroupRegistry.removeAccess(uid(thing.getUID()));
    }

    @Override
    public void updated(Provider<Thing> provider, Thing oldThing, Thing thing) {
    }

    private String text(String key, @Nullable Locale locale, Object... arguments) {
        return Objects.requireNonNullElse(
                translationProvider.getText(FrameworkUtil.getBundle(ThingActionToolGroupProvider.class),
                        "tool-group.thing-actions." + key, null, locale, arguments),
                key);
    }

    private class ThingToolGroup implements ToolGroup {
        private final ThingUID thingUID;

        ThingToolGroup(ThingUID thingUID) {
            this.thingUID = thingUID;
        }

        @Override
        public String getUID() {
            return uid(thingUID);
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            Thing thing = thingRegistry.get(thingUID);
            String label = thing != null ? thing.getLabel() : null;
            return label != null && !label.isBlank() ? label : thingUID.getAsString();
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return text("description", locale, thingUID.getAsString());
        }

        @Override
        public @Nullable String getSection(@Nullable Locale locale) {
            return text("section", locale);
        }

        @Override
        public boolean hasToolAccess() {
            return true;
        }
    }
}
