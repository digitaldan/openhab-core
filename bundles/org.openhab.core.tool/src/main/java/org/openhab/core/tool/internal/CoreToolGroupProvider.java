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

import static org.openhab.core.tool.ToolGroupRegistry.*;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.registry.AbstractProvider;
import org.openhab.core.i18n.TranslationProvider;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupProvider;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link CoreToolGroupProvider} provides the groups of the tools that openHAB itself offers.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolGroupProvider.class, immediate = true)
public class CoreToolGroupProvider extends AbstractProvider<ToolGroup> implements ToolGroupProvider {

    private final TranslationProvider translationProvider;
    private final List<ToolGroup> groups;

    @Activate
    public CoreToolGroupProvider(final @Reference TranslationProvider translationProvider) {
        this.translationProvider = translationProvider;
        groups = List.of( //
                new Group(ITEMS, ToolAccess.EVERYONE, false, false), //
                new Group(UNSHARED_ITEMS, ToolAccess.OFF, false, false), //
                new Group(GENERAL, ToolAccess.EVERYONE, false, false), //
                new Group(SCHEDULES, ToolAccess.EVERYONE, false, false), //
                new Group(RULE_TOOLS, ToolAccess.EVERYONE, false, true), //
                new Group(MODEL, ToolAccess.OFF, true, false), //
                new Group(RULES, ToolAccess.OFF, true, false));
    }

    @Override
    public Collection<ToolGroup> getAll() {
        return groups;
    }

    private String text(String uid, String key, @Nullable Locale locale) {
        String text = translationProvider.getText(FrameworkUtil.getBundle(CoreToolGroupProvider.class),
                "tool-group." + uid + "." + key, null, locale);
        return Objects.requireNonNullElse(text, uid);
    }

    private class Group implements ToolGroup {
        private final String uid;
        private final ToolAccess defaultAccess;
        private final boolean administratorsOnly;
        private final boolean toolAccess;

        Group(String uid, ToolAccess defaultAccess, boolean administratorsOnly, boolean toolAccess) {
            this.uid = uid;
            this.defaultAccess = defaultAccess;
            this.administratorsOnly = administratorsOnly;
            this.toolAccess = toolAccess;
        }

        @Override
        public String getUID() {
            return uid;
        }

        @Override
        public String getLabel(@Nullable Locale locale) {
            return text(uid, "label", locale);
        }

        @Override
        public String getDescription(@Nullable Locale locale) {
            return text(uid, "description", locale);
        }

        @Override
        public @Nullable String getSection(@Nullable Locale locale) {
            return RULE_TOOLS.equals(uid) ? text(uid, "section", locale) : null;
        }

        @Override
        public ToolAccess getDefaultAccess() {
            return defaultAccess;
        }

        @Override
        public boolean isAdministratorsOnly() {
            return administratorsOnly;
        }

        @Override
        public boolean hasToolAccess() {
            return toolAccess;
        }
    }
}
