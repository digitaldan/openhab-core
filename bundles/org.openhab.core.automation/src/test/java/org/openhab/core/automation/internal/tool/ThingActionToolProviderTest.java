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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.measure.quantity.Temperature;

import org.eclipse.jdt.annotation.NonNull;
import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openhab.core.automation.module.provider.AnnotationActionModuleTypeHelper;
import org.openhab.core.automation.module.provider.i18n.ModuleTypeI18nService;
import org.openhab.core.automation.type.ModuleType;
import org.openhab.core.automation.util.ActionInputsHelper;
import org.openhab.core.common.registry.ProviderChangeListener;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.i18n.UnitProvider;
import org.openhab.core.library.unit.SIUnits;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.thing.binding.builder.ThingBuilder;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolInputType;

/**
 * Tests for the {@link ThingActionToolProvider}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@ExtendWith(MockitoExtension.class)
@NonNullByDefault
public class ThingActionToolProviderTest {

    private static final ThingTypeUID THING_TYPE_UID = new ThingTypeUID("binding", "thing-type");
    private static final String THING1 = "binding:thing-type:thing1";
    private static final String THING2 = "binding:thing-type:thing2";

    private @Mock @NonNullByDefault({}) ModuleTypeI18nService moduleTypeI18nServiceMock;
    private @Mock @NonNullByDefault({}) LocaleProvider localeProviderMock;
    private @Mock @NonNullByDefault({}) TimeZoneProvider timeZoneProviderMock;
    private @Mock @NonNullByDefault({}) UnitProvider unitProviderMock;
    private @Mock @NonNullByDefault({}) ThingHandler handler1Mock;
    private @Mock @NonNullByDefault({}) ThingHandler handler2Mock;
    private @Mock @NonNullByDefault({}) ProviderChangeListener<@NonNull Tool> listenerMock;

    private @NonNullByDefault({}) AnnotationActionModuleTypeHelper moduleTypeHelper;
    private @NonNullByDefault({}) ThingActionToolProvider provider;
    private final TestThingActions actions1 = new TestThingActions();
    private final TestThingActions actions2 = new TestThingActions();

    @BeforeEach
    public void setUp() {
        lenient().when(unitProviderMock.getUnit(Temperature.class)).thenReturn(SIUnits.CELSIUS);
        lenient().when(moduleTypeI18nServiceMock.getModuleTypePerLocale(any(ModuleType.class), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(localeProviderMock.getLocale()).thenReturn(Locale.ENGLISH);
        lenient().when(handler1Mock.getThing())
                .thenReturn(ThingBuilder.create(THING_TYPE_UID, "thing1").withLabel("Speaker").build());
        lenient().when(handler2Mock.getThing()).thenReturn(ThingBuilder.create(THING_TYPE_UID, "thing2").build());
        actions1.setThingHandler(handler1Mock);
        actions2.setThingHandler(handler2Mock);

        ActionInputsHelper actionInputsHelper = new ActionInputsHelper(timeZoneProviderMock, unitProviderMock);
        moduleTypeHelper = new AnnotationActionModuleTypeHelper(actionInputsHelper);
        provider = new ThingActionToolProvider(moduleTypeHelper, actionInputsHelper, moduleTypeI18nServiceMock,
                localeProviderMock);
        provider.addProviderChangeListener(listenerMock);
    }

    @Test
    public void toolsAreOnlyOfferedWhenEnabled() {
        provider.addThingActions(actions1);
        provider.activate(Map.of());
        assertThat(provider.getAll(), is(empty()));

        provider.modified(Map.of("enabled", true));
        assertThat(provider.getAll(), hasSize(5));
        verify(listenerMock, times(5)).added(eq(provider), any(Tool.class));

        provider.modified(Map.of("enabled", "false"));
        assertThat(provider.getAll(), is(empty()));
        verify(listenerMock, times(5)).removed(eq(provider), any(Tool.class));
    }

    @Test
    public void toolsCanBeLimitedToSomeThings() {
        provider.addThingActions(actions1);
        provider.addThingActions(actions2);

        provider.activate(Map.of("enabled", true, "things", List.of(THING2)));
        assertEquals(List.of(THING2), thingUIDs());

        provider.modified(Map.of("enabled", true, "things", THING1 + ", " + THING2));
        assertThat(thingUIDs(), containsInAnyOrder(THING1, THING2));

        provider.modified(Map.of("enabled", true, "things", List.of(THING1)));
        assertEquals(List.of(THING1), thingUIDs());
        verify(listenerMock, times(5)).removed(eq(provider), any(Tool.class));

        provider.modified(Map.of("enabled", true));
        assertThat(thingUIDs(), containsInAnyOrder(THING1, THING2));
    }

    @Test
    public void toolsAreAdminOnlyUnlessTheirThingIsListed() {
        provider.addThingActions(actions1);
        provider.activate(Map.of("enabled", true));
        assertThat(provider.getAll(), hasSize(5));
        assertTrue(provider.getAll().stream().allMatch(Tool::isAdminOnly));

        provider.modified(Map.of("enabled", true, "things", List.of(THING1)));
        assertThat(provider.getAll(), hasSize(5));
        assertTrue(provider.getAll().stream().noneMatch(Tool::isAdminOnly));
        verify(listenerMock, times(5)).updated(eq(provider), any(Tool.class), any(Tool.class));

        provider.addThingActions(actions2);
        assertTrue(provider.getAll().stream().noneMatch(Tool::isAdminOnly));

        provider.modified(Map.of("enabled", true));
        assertThat(provider.getAll(), hasSize(10));
        assertTrue(provider.getAll().stream().allMatch(Tool::isAdminOnly));
    }

    @Test
    public void toolsFollowThingActions() {
        provider.activate(Map.of("enabled", true));

        provider.addThingActions(actions1);
        assertThat(provider.getAll(), hasSize(5));
        verify(listenerMock, times(5)).added(eq(provider), any(Tool.class));

        provider.addThingActions(actions2);
        assertThat(provider.getAll(), hasSize(10));

        provider.removeThingActions(actions1);
        assertEquals(List.of(THING2), thingUIDs());
        verify(listenerMock, times(5)).removed(eq(provider), any(Tool.class));

        provider.removeThingActions(actions2);
        assertThat(provider.getAll(), is(empty()));
        verify(listenerMock, times(10)).removed(eq(provider), any(Tool.class));
    }

    @Test
    public void toolUidContainsThingAndModuleType() throws NoSuchMethodException {
        provider.activate(Map.of("enabled", true));
        provider.addThingActions(actions1);

        Method method = TestThingActions.class.getMethod("reboot");
        String uid = "thing-action:" + THING1 + ":" + moduleTypeHelper.getModuleIdFromMethod("test", method);
        Tool tool = provider.getAll().stream().filter(t -> t.getUID().equals(uid)).findFirst().orElseThrow();

        assertTrue(uid.startsWith("thing-action:binding:thing-type:thing1:test.reboot#"));
        assertEquals(Set.of("thing-action", "binding"), tool.getTags());
        assertEquals(ToolEffect.CHANGE, tool.getEffect());
        assertTrue(tool.isAdminOnly());
        assertEquals("Reboot (Speaker)", tool.getLabel(null));
        assertEquals("Reboot\nThing: Speaker (" + THING1 + ")", tool.getDescription(null));
    }

    @Test
    public void unsupportedAndHiddenActionsAreSkipped() {
        provider.activate(Map.of("enabled", true));
        provider.addThingActions(actions1);

        List<String> uids = provider.getAll().stream().map(Tool::getUID).toList();
        assertThat(uids, hasItem(containsString(":test.reboot#")));
        assertThat(uids, not(hasItem(containsString(":test.sendState#"))));
        assertThat(uids, not(hasItem(containsString(":test.hidden#"))));
    }

    @Test
    public void inputTypesAreMapped() {
        provider.activate(Map.of("enabled", true));
        provider.addThingActions(actions1);

        assertEquals(List.of(new ToolInput("text", ToolInputType.STRING, "The text to send", true),
                new ToolInput("repeat", ToolInputType.INTEGER, "Repeat", false),
                new ToolInput("loud", ToolInputType.BOOLEAN, "", false)), inputs("sendMessage"));
        assertEquals(List.of(new ToolInput("level", ToolInputType.NUMBER, "", false),
                new ToolInput("amount", ToolInputType.NUMBER, "", false),
                new ToolInput("value", ToolInputType.NUMBER, "", false),
                new ToolInput("total", ToolInputType.INTEGER, "", false)), inputs("setValues"));
        assertEquals(
                List.of(new ToolInput("temperature", ToolInputType.STRING, "a number with a unit, e.g. 10 ℃", true),
                        new ToolInput("time", ToolInputType.STRING, "a time, e.g. 10:15:30", false)),
                inputs("setTemperature"));
        assertEquals(List.of(), inputs("reboot"));
    }

    private List<ToolInput> inputs(String method) {
        return provider.getAll().stream().filter(tool -> tool.getUID().contains(":test." + method + "#")).findFirst()
                .orElseThrow().getInputs(null);
    }

    private List<String> thingUIDs() {
        return provider.getAll().stream().map(tool -> ((ThingActionTool) tool).getThingUID().getAsString()).distinct()
                .toList();
    }
}
