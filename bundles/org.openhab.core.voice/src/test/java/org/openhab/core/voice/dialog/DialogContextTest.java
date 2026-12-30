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
package org.openhab.core.voice.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.core.audio.AudioSink;
import org.openhab.core.audio.AudioSource;
import org.openhab.core.voice.stt.STTService;
import org.openhab.core.voice.text.HumanLanguageInterpreter;
import org.openhab.core.voice.tts.TTSService;

/**
 * Tests for {@link DialogContext}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class DialogContextTest {

    @Test
    public void allToolsAreOfferedByDefault() {
        assertEquals(List.of("*"), builder().build().toolIds());
    }

    @Test
    public void withToolIdsReplacesTheToolIds() {
        DialogContext.Builder builder = builder();

        builder.withToolIds(List.of("item-command"));
        assertEquals(List.of("item-command"), builder.build().toolIds());

        builder.withToolIds(List.of());
        assertTrue(builder.build().toolIds().isEmpty());
    }

    private static DialogContext.Builder builder() {
        return new DialogContext.Builder("keyword", Locale.ENGLISH).withSource(mock(AudioSource.class))
                .withSink(mock(AudioSink.class)).withSTT(mock(STTService.class)).withTTS(mock(TTSService.class))
                .withHLI(mock(HumanLanguageInterpreter.class));
    }
}
