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

import static java.util.stream.Collectors.toSet;
import static org.hamcrest.MatcherAssert.assertThat;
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
import java.util.Set;
import java.util.stream.Stream;

import javax.measure.quantity.Temperature;

import org.eclipse.jdt.annotation.NonNull;
import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openhab.core.automation.module.provider.AnnotationActionModuleTypeHelper;
import org.openhab.core.automation.module.provider.i18n.ModuleTypeI18nService;
import org.openhab.core.automation.type.ModuleType;
import org.openhab.core.automation.util.ActionInputsHelper;
import org.openhab.core.common.registry.ProviderChangeListener;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.i18n.TranslationProvider;
import org.openhab.core.i18n.UnitProvider;
import org.openhab.core.library.unit.SIUnits;
import org.openhab.core.thing.ManagedThingProvider;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingRegistry;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.thing.binding.builder.ThingBuilder;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolEffect;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupRegistry;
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
    private static final String GROUP1 = "thing-actions.binding.thing-type.thing1";
    private static final String GROUP2 = "thing-actions.binding.thing-type.thing2";

    private @Mock @NonNullByDefault({}) ModuleTypeI18nService moduleTypeI18nServiceMock;
    private @Mock @NonNullByDefault({}) LocaleProvider localeProviderMock;
    private @Mock @NonNullByDefault({}) TimeZoneProvider timeZoneProviderMock;
    private @Mock @NonNullByDefault({}) UnitProvider unitProviderMock;
    private @Mock @NonNullByDefault({}) ThingHandler handler1Mock;
    private @Mock @NonNullByDefault({}) ThingHandler handler2Mock;
    private @Mock @NonNullByDefault({}) ProviderChangeListener<@NonNull Tool> listenerMock;

    private @Mock @NonNullByDefault({}) ProviderChangeListener<@NonNull ToolGroup> groupListenerMock;
    private @Mock @NonNullByDefault({}) ThingRegistry thingRegistryMock;
    private @Mock @NonNullByDefault({}) ManagedThingProvider managedThingProviderMock;
    private @Mock @NonNullByDefault({}) ToolGroupRegistry toolGroupRegistryMock;

    private @NonNullByDefault({}) ThingActionToolGroupProvider groupProvider;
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

        lenient().when(thingRegistryMock.get(any()))
                .thenAnswer(invocation -> Stream.of(handler1Mock.getThing(), handler2Mock.getThing())
                        .filter(thing -> thing.getUID().equals(invocation.getArgument(0))).findFirst().orElse(null));
        groupProvider = new ThingActionToolGroupProvider(mock(TranslationProvider.class), thingRegistryMock,
                managedThingProviderMock, toolGroupRegistryMock);
        groupProvider.addProviderChangeListener(groupListenerMock);

        ActionInputsHelper actionInputsHelper = new ActionInputsHelper(timeZoneProviderMock, unitProviderMock);
        moduleTypeHelper = new AnnotationActionModuleTypeHelper(actionInputsHelper);
        provider = new ThingActionToolProvider(moduleTypeHelper, actionInputsHelper, moduleTypeI18nServiceMock,
                localeProviderMock, groupProvider);
        provider.addProviderChangeListener(listenerMock);
    }

    @Test
    public void toolsBelongToTheGroupOfTheirThing() {
        provider.addThingActions(actions1);
        provider.addThingActions(actions2);

        assertThat(provider.getAll(), hasSize(10));
        assertEquals(Set.of(GROUP1, GROUP2), provider.getAll().stream().map(Tool::getGroup).collect(toSet()));
        assertEquals(Set.of(GROUP1, GROUP2), groupUIDs());
        ToolGroup group = groupProvider.getAll().stream().filter(g -> GROUP1.equals(g.getUID())).findFirst()
                .orElseThrow();
        assertEquals("Speaker", group.getLabel(null));
        assertEquals(ToolAccess.OFF, group.getDefaultAccess());
        assertTrue(group.hasToolAccess());
        assertFalse(group.isAdministratorsOnly());
    }

    @Test
    public void groupsExistAsLongAsTheThingHasTools() {
        InOrder order = inOrder(groupListenerMock, listenerMock);
        provider.addThingActions(actions1);
        order.verify(groupListenerMock).added(eq(groupProvider), any(ToolGroup.class));
        order.verify(listenerMock, times(5)).added(eq(provider), any(Tool.class));

        provider.addThingActions(actions2);
        provider.removeThingActions(actions1);
        order.verify(listenerMock, times(5)).removed(eq(provider), any(Tool.class));
        order.verify(groupListenerMock).removed(eq(groupProvider), any(ToolGroup.class));
        assertEquals(Set.of(GROUP2), groupUIDs());
        verify(toolGroupRegistryMock, never()).removeAccess(any());
    }

    @Test
    public void accessIsRemovedWhenTheThingIsDeletedOrCreated() {
        Thing thing = handler1Mock.getThing();
        groupProvider.updated(managedThingProviderMock, thing, thing);
        verify(toolGroupRegistryMock, never()).removeAccess(any());

        verify(managedThingProviderMock).addProviderChangeListener(groupProvider);
        groupProvider.removed(managedThingProviderMock, thing);
        verify(toolGroupRegistryMock).removeAccess(GROUP1);
        groupProvider.added(managedThingProviderMock, thing);
        verify(toolGroupRegistryMock, times(2)).removeAccess(GROUP1);
    }

    @Test
    public void groupsOfThingsThatOnlyDifferInCaseDiffer() {
        Set<String> uids = Stream.of("dev1", "Dev1", "_dev1", "_Dev1", "DEV1", "D_ev1", "__dev1")
                .map(id -> ThingActionToolGroupProvider.uid(new ThingUID(THING_TYPE_UID, id)).toLowerCase(Locale.ROOT))
                .collect(toSet());

        assertThat(uids, hasSize(7));
        assertEquals("thing-actions.binding.thing-type._dev__1",
                ThingActionToolGroupProvider.uid(new ThingUID(THING_TYPE_UID, "Dev_1")).toLowerCase(Locale.ROOT));
    }

    @Test
    public void accessNameDoesNotDependOnTheInputs() {
        provider.addThingActions(actions1);

        assertThat(provider.getAll().stream().map(Tool::getAccessName).toList(), hasItem("test.reboot"));
        assertTrue(provider.getAll().stream().map(Tool::getAccessName).noneMatch(name -> name.contains("#")));
    }

    @Test
    public void toolsFollowThingActions() {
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
        provider.addThingActions(actions1);

        Method method = TestThingActions.class.getMethod("reboot");
        String uid = "thing-action:" + THING1 + ":" + moduleTypeHelper.getModuleIdFromMethod("test", method);
        Tool tool = provider.getAll().stream().filter(t -> t.getUID().equals(uid)).findFirst().orElseThrow();

        assertTrue(uid.startsWith("thing-action:binding:thing-type:thing1:test.reboot#"));
        assertEquals(Set.of("thing-action", "binding"), tool.getTags());
        assertEquals(ToolEffect.RISKY, tool.getEffect());
        assertEquals("Reboot (Speaker)", tool.getLabel(null));
        assertEquals("Reboot\nThing: Speaker (" + THING1 + ")", tool.getDescription(null));
    }

    @Test
    public void unsupportedAndHiddenActionsAreSkipped() {
        provider.addThingActions(actions1);

        List<String> uids = provider.getAll().stream().map(Tool::getUID).toList();
        assertThat(uids, hasItem(containsString(":test.reboot#")));
        assertThat(uids, not(hasItem(containsString(":test.sendState#"))));
        assertThat(uids, not(hasItem(containsString(":test.hidden#"))));
    }

    @Test
    public void inputTypesAreMapped() {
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

    private Set<String> groupUIDs() {
        return groupProvider.getAll().stream().map(ToolGroup::getUID).collect(toSet());
    }

    private List<String> thingUIDs() {
        return provider.getAll().stream().map(tool -> ((ThingActionTool) tool).getThingUID().getAsString()).distinct()
                .toList();
    }
}
