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
package org.openhab.core.tool;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link ToolNames}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolNamesTest {

    @Test
    public void validUidIsUnchanged() {
        assertThat(ToolNames.forModel("item-send-command"), is("item-send-command"));
    }

    @Test
    public void invalidCharactersAreReplacedAndHashed() {
        String name = ToolNames.forModel("rule:morning");

        assertThat(name, matchesPattern("rule_morning_[0-9a-f]{8}"));
        assertThat(ToolNames.forModel("rule:morning"), is(name));
        assertThat(ToolNames.forModel("rule_morning"), is(not(name)));
    }

    @Test
    public void longUidIsShortened() {
        String name = ToolNames.forModel("mcp:" + "a".repeat(100));

        assertThat(name.length(), is(ToolNames.MAX_LENGTH));
        assertThat(name, matchesPattern("[A-Za-z0-9_-]+"));
    }
}
