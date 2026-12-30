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

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Map;

import javax.measure.quantity.Temperature;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Visibility;
import org.openhab.core.automation.annotation.ActionInput;
import org.openhab.core.automation.annotation.ActionOutput;
import org.openhab.core.automation.annotation.RuleAction;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.thing.binding.ThingActions;
import org.openhab.core.thing.binding.ThingActionsScope;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.types.State;

/**
 * The {@link TestThingActions} class holds Thing actions with the input and output types the tests need.
 *
 * @author Dan Cunningham - Initial contribution
 */
@ThingActionsScope(name = "test")
@NonNullByDefault
public class TestThingActions implements ThingActions {

    private @Nullable ThingHandler handler;

    @Nullable
    QuantityType<Temperature> temperature;
    @Nullable
    LocalTime time;

    @RuleAction(label = "Send Message", description = "Sends a message to the device.")
    public @ActionOutput(name = "result", type = "java.lang.String") String sendMessage(
            @ActionInput(name = "text", label = "Text", description = "The text to send", required = true) String text,
            @ActionInput(name = "repeat", label = "Repeat", defaultValue = "2") int repeat,
            @ActionInput(name = "loud") boolean loud) {
        return "Sent " + text + " " + repeat + " times" + (loud ? " loudly" : "");
    }

    @RuleAction(label = "Set Values")
    public @ActionOutput(name = "summary", type = "java.lang.String") @ActionOutput(name = "count", type = "java.lang.Integer") Map<String, Object> setValues(
            @ActionInput(name = "level") double level, @ActionInput(name = "amount") @Nullable BigDecimal amount,
            @ActionInput(name = "value") @Nullable DecimalType value, @ActionInput(name = "total") long total) {
        return Map.of("count", 4, "summary", level + "/" + amount + "/" + value + "/" + total);
    }

    @RuleAction(label = "Set Temperature")
    public void setTemperature(
            @ActionInput(name = "temperature", type = "QuantityType<Temperature>", required = true) QuantityType<Temperature> temperature,
            @ActionInput(name = "time") @Nullable LocalTime time) {
        this.temperature = temperature;
        this.time = time;
    }

    @RuleAction(label = "Reboot")
    public void reboot() {
    }

    @RuleAction(label = "Fail")
    public void fail() {
        throw new IllegalStateException("Device is offline");
    }

    @RuleAction(label = "Send State")
    public void sendState(@ActionInput(name = "state") State state) {
    }

    @RuleAction(label = "Hidden", visibility = Visibility.HIDDEN)
    public void hidden() {
    }

    @Override
    public void setThingHandler(ThingHandler handler) {
        this.handler = handler;
    }

    @Override
    public @Nullable ThingHandler getThingHandler() {
        return handler;
    }
}
