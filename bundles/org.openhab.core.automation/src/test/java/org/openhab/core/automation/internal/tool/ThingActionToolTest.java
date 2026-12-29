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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.measure.quantity.Temperature;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openhab.core.automation.module.provider.AnnotationActionModuleTypeHelper;
import org.openhab.core.automation.module.provider.i18n.ModuleTypeI18nService;
import org.openhab.core.automation.type.ActionType;
import org.openhab.core.automation.type.Input;
import org.openhab.core.automation.type.ModuleType;
import org.openhab.core.automation.util.ActionInputsHelper;
import org.openhab.core.i18n.LocaleProvider;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.i18n.UnitProvider;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.library.unit.SIUnits;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.thing.binding.builder.ThingBuilder;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolSource;

/**
 * Tests for the {@link ThingActionTool}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@ExtendWith(MockitoExtension.class)
@NonNullByDefault
public class ThingActionToolTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null), null);

    private @Mock @NonNullByDefault({}) ModuleTypeI18nService moduleTypeI18nServiceMock;
    private @Mock @NonNullByDefault({}) LocaleProvider localeProviderMock;
    private @Mock @NonNullByDefault({}) TimeZoneProvider timeZoneProviderMock;
    private @Mock @NonNullByDefault({}) UnitProvider unitProviderMock;
    private @Mock @NonNullByDefault({}) ThingHandler handlerMock;

    private final TestThingActions actions = new TestThingActions();
    private @NonNullByDefault({}) ThingActionToolProvider provider;

    @BeforeEach
    public void setUp() {
        lenient().when(unitProviderMock.getUnit(Temperature.class)).thenReturn(SIUnits.CELSIUS);
        lenient().when(moduleTypeI18nServiceMock.getModuleTypePerLocale(any(ModuleType.class), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(localeProviderMock.getLocale()).thenReturn(Locale.ENGLISH);
        lenient().when(handlerMock.getThing()).thenReturn(
                ThingBuilder.create(new ThingTypeUID("binding", "thing-type"), "thing1").withLabel("Speaker").build());
        actions.setThingHandler(handlerMock);

        ActionInputsHelper actionInputsHelper = new ActionInputsHelper(timeZoneProviderMock, unitProviderMock);
        provider = new ThingActionToolProvider(new AnnotationActionModuleTypeHelper(actionInputsHelper),
                actionInputsHelper, moduleTypeI18nServiceMock, localeProviderMock,
                mock(ThingActionToolGroupProvider.class));
        provider.addThingActions(actions);
    }

    @Test
    public void callConvertsInputsAndReturnsTheOutput() throws ToolException {
        String result = tool("sendMessage").call(Map.of("text", "Hello", "repeat", 3L, "loud", true), CONTEXT);

        assertEquals("Sent Hello 3 times loudly", result);
    }

    @Test
    public void callUsesDefaultValuesForMissingInputs() throws ToolException {
        String result = tool("sendMessage").call(Map.of("text", "Hello"), CONTEXT);

        assertEquals("Sent Hello 2 times", result);
    }

    @Test
    public void callListsSeveralOutputsInTheirOrder() throws ToolException {
        String result = tool("setValues").call(Map.of("level", new BigDecimal("1.5"), "amount", new BigDecimal("2.25"),
                "value", new BigDecimal("3"), "total", 4L), CONTEXT);

        assertEquals("summary: 1.5/2.25/3/4\ncount: 4", result);
    }

    @Test
    public void callConvertsTextToQuantityAndTime() throws ToolException {
        Tool tool = tool("setTemperature");

        assertEquals("Done.", tool.call(Map.of("temperature", "21.5 °C", "time", "10:15:30"), CONTEXT));
        assertEquals(new QuantityType<>(new BigDecimal("21.5"), SIUnits.CELSIUS), actions.temperature);
        assertEquals(LocalTime.of(10, 15, 30), actions.time);

        // The unit of the example in the input description is accepted too.
        tool.call(Map.of("temperature", "10 ℃"), CONTEXT);
        assertEquals(new QuantityType<>(new BigDecimal("10"), SIUnits.CELSIUS), actions.temperature);
        assertNull(actions.time);
    }

    @Test
    public void callRejectsAnInvalidInput() {
        Tool tool = tool("setTemperature");

        ToolException e = assertThrows(ToolException.class, () -> tool.call(Map.of("temperature", "warm"), CONTEXT));
        assertEquals("Invalid value 'warm' for input 'temperature', expected a number with a unit, e.g. 10 ℃.",
                e.getMessage());
        assertNull(actions.temperature);
    }

    @Test
    public void callReportsAFailingAction() {
        Tool tool = tool("fail");

        ToolException e = assertThrows(ToolException.class, () -> tool.call(Map.of(), CONTEXT));
        assertEquals("The action failed: Device is offline", e.getMessage());
        assertFalse(e.isUnrecoverable());
        assertInstanceOf(IllegalStateException.class, e.getCause());
    }

    @Test
    public void labelsAreLocalized() {
        when(moduleTypeI18nServiceMock.getModuleTypePerLocale(any(ModuleType.class), eq(Locale.GERMAN), any()))
                .thenAnswer(invocation -> {
                    ActionType type = invocation.getArgument(0);
                    List<Input> inputs = type.getInputs().stream()
                            .map(input -> new Input(input.getName(), input.getType(), input.getLabel(),
                                    "Der Text " + input.getName(), input.getTags(), input.isRequired(),
                                    input.getReference(), input.getDefaultValue()))
                            .toList();
                    return new ActionType(type.getUID(), type.getConfigurationDescriptions(), "Nachricht senden",
                            "Sendet eine Nachricht.", type.getTags(), type.getVisibility(), inputs, type.getOutputs());
                });
        Tool tool = tool("sendMessage");

        assertEquals("Nachricht senden (Speaker)", tool.getLabel(Locale.GERMAN));
        assertEquals("Sendet eine Nachricht.\nThing: Speaker (binding:thing-type:thing1)",
                tool.getDescription(Locale.GERMAN));
        assertEquals("Der Text text", tool.getInputs(Locale.GERMAN).getFirst().description());
        assertEquals("Send Message (Speaker)", tool.getLabel(null));
        verify(moduleTypeI18nServiceMock).getModuleTypePerLocale(any(ModuleType.class), eq(Locale.ENGLISH), any());
    }

    private Tool tool(String method) {
        return provider.getAll().stream().filter(tool -> tool.getUID().contains(":test." + method + "#")).findFirst()
                .orElseThrow();
    }
}
