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
package org.openhab.core.tools.internal;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Tests for {@link GeminiInterpreterIdUpgrader}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class GeminiInterpreterIdUpgraderTest {

    private static final String VOICE_CONFIG = """
            :org.apache.felix.configadmin.revision:=L"3"
            defaultHLI="rulehli,gemini"
            defaultTTS="voicerss"
            service.pid="org.openhab.voice"
            """;
    private static final String DIALOGS = """
            {
              "kitchen": {
                "class": "org.openhab.core.voice.dialog.DialogRegistration",
                "value": {
                  "sinkId": "kitchen-speaker",
                  "hliIds": ["gemini", "gemini:other", "rulehli"]
                }
              }
            }
            """;

    private @TempDir @NonNullByDefault({}) Path userdata;
    private @TempDir @NonNullByDefault({}) Path conf;

    private final GeminiInterpreterIdUpgrader upgrader = new GeminiInterpreterIdUpgrader();

    @BeforeEach
    public void setUp() throws IOException {
        write(userdata.resolve("config/org/openhab/voice.config"), VOICE_CONFIG);
        write(userdata.resolve("etc/org.openhab.voice.cfg"), "defaultHLI = gemini\ndefaultSTT = whisper\n");
        write(userdata.resolve("jsondb/org.openhab.core.voice.dialog.DialogRegistration.json"), DIALOGS);
        write(conf.resolve("services/runtime.cfg"),
                "org.openhab.voice:defaultHLI=[gemini, rulehli]\norg.openhab.audio:defaultSink=gemini\n");
    }

    @Test
    public void movesEverySettingToTheInterpreterOfTheOnlyThing() throws IOException {
        managedThings("gemini:account:home", "chatgpt:account:other");

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals(VOICE_CONFIG.replace("rulehli,gemini", "rulehli,gemini:home"),
                read(userdata.resolve("config/org/openhab/voice.config")));
        assertEquals("defaultHLI = gemini:home\ndefaultSTT = whisper\n",
                read(userdata.resolve("etc/org.openhab.voice.cfg")));
        assertEquals("org.openhab.voice:defaultHLI=[gemini:home, rulehli]\norg.openhab.audio:defaultSink=gemini\n",
                read(conf.resolve("services/runtime.cfg")));
        JsonObject dialog = JsonParser
                .parseString(read(userdata.resolve("jsondb/org.openhab.core.voice.dialog.DialogRegistration.json")))
                .getAsJsonObject().getAsJsonObject("kitchen").getAsJsonObject("value");
        assertEquals("[\"gemini:home\",\"gemini:other\",\"rulehli\"]", dialog.get("hliIds").toString());
        assertEquals("kitchen-speaker", dialog.get("sinkId").getAsString());
    }

    @Test
    public void findsAThingDefinedInAFile() throws IOException {
        write(conf.resolve("things/ai.things"), "Thing gemini:account:fromfile \"Gemini\" [ apiKey=\"x\" ]\n");

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI = gemini:fromfile\ndefaultSTT = whisper\n",
                read(userdata.resolve("etc/org.openhab.voice.cfg")));
    }

    @Test
    public void changesNothingWithSeveralThings() throws IOException {
        managedThings("gemini:account:home");
        write(conf.resolve("yaml/things.yaml"), "things:\n  gemini:account:office:\n    label: Office\n");

        assertTrue(upgrader.execute(userdata, conf));

        assertUnchanged();
    }

    @Test
    public void changesNothingWithoutAThing() throws IOException {
        assertTrue(upgrader.execute(userdata, conf));

        assertUnchanged();
    }

    @Test
    public void runningTwiceChangesNothingMore() throws IOException {
        managedThings("gemini:account:home");
        assertTrue(upgrader.execute(userdata, conf));
        String voiceConfig = read(userdata.resolve("config/org/openhab/voice.config"));

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals(voiceConfig, read(userdata.resolve("config/org/openhab/voice.config")));
    }

    @Test
    public void failsWithoutUserdata() {
        assertFalse(upgrader.execute(null, conf));
    }

    private void assertUnchanged() throws IOException {
        assertEquals(VOICE_CONFIG, read(userdata.resolve("config/org/openhab/voice.config")));
        assertEquals(DIALOGS, read(userdata.resolve("jsondb/org.openhab.core.voice.dialog.DialogRegistration.json")));
    }

    private void managedThings(String... uids) throws IOException {
        JsonObject things = new JsonObject();
        for (String uid : uids) {
            things.add(uid, new JsonObject());
        }
        write(userdata.resolve("jsondb/org.openhab.core.thing.Thing.json"), things.toString());
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
