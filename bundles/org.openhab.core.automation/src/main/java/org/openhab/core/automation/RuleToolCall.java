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
package org.openhab.core.automation;

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The {@link RuleToolCall} class represents a call of a rule through its tool trigger. The rule gets it as the
 * {@code toolCall} output of the trigger, and uses it to reply to the call or to decline it.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public class RuleToolCall {

    private final Map<String, Object> inputs;
    private final @Nullable String text;
    private final @Nullable String location;
    private volatile @Nullable String reply;
    private volatile boolean declined;

    /**
     * Creates a call.
     *
     * @param inputs the input values, keyed by input name
     * @param text the text the user spoke or typed when a sentence matched, or {@code null} for other calls
     * @param location the name of the location Item the call refers to, or {@code null} if unknown
     */
    public RuleToolCall(Map<String, Object> inputs, @Nullable String text, @Nullable String location) {
        this.inputs = Map.copyOf(inputs);
        this.text = text;
        this.location = location;
    }

    /**
     * Returns the input values of the call.
     *
     * @return the input values, keyed by input name
     */
    public Map<String, Object> getInputs() {
        return inputs;
    }

    /**
     * Returns the value of an input.
     *
     * @param name the name of the input
     * @return the value, or {@code null} if the input was not given
     */
    public @Nullable Object getInput(String name) {
        return inputs.get(name);
    }

    /**
     * Returns the text the user spoke or typed when one of the rule's sentences matched.
     *
     * @return the text, or {@code null} if the call did not come from a sentence
     */
    public @Nullable String getText() {
        return text;
    }

    /**
     * Returns the location the call refers to. This is the spoken location if there is one, otherwise the location of
     * the speaker.
     *
     * @return the name of the location Item, or {@code null} if unknown
     */
    public @Nullable String getLocation() {
        return location;
    }

    /**
     * Sets the text returned to the caller.
     *
     * @param text the reply
     */
    public void reply(String text) {
        reply = text;
    }

    /**
     * Declines the call, so the request is passed on to the next matching sentence or interpreter. Call it before
     * acting on the request.
     */
    public void decline() {
        declined = true;
    }

    /**
     * Returns the text returned to the caller.
     *
     * @return the reply, or {@code null} if none was set
     */
    public @Nullable String getReply() {
        return reply;
    }

    /**
     * Returns whether the call was declined.
     *
     * @return {@code true} if the call was declined
     */
    public boolean isDeclined() {
        return declined;
    }
}
