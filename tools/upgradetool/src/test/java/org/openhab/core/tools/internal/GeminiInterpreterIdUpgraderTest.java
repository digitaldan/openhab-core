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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
    public void followsLinkedFolders(@TempDir Path linked) throws IOException {
        write(linked.resolve("ai.things"), "Thing gemini:account:linked\n");
        Files.createSymbolicLink(conf.resolve("things"), linked);

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI = gemini:linked\ndefaultSTT = whisper\n",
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

    @ParameterizedTest
    @CsvSource({ "(,)", "[,'  ]'" })
    public void upgradesAListWrittenByFelix(String open, String close) throws IOException {
        managedThings("gemini:account:home");
        Path file = userdata.resolve("config/org/openhab/voice.config");
        String content = "defaultHLI=" + open + " \\\r\n  \"gemini\", \\\r\n  \"rulehli\", \\\r\n" + close
                + "\r\ndefaultTTS=\"gemini\"\r\nother=( \\\r\n  \"gemini\", \\\r\n)\r\n";
        write(file, content);

        assertTrue(upgrader.execute(userdata, conf));
        assertTrue(upgrader.execute(userdata, conf));

        assertEquals(content.replaceFirst("gemini", "gemini:home"), read(file));
    }

    @Test
    public void upgradesAStringWithEscapedSpacesWrittenByFelix() throws IOException {
        managedThings("gemini:account:home");
        Path file = userdata.resolve("config/org/openhab/voice.config");
        write(file, "defaultHLI=\"rulehli,\\ gemini\"\r\n");

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI=\"rulehli,\\ gemini:home\"\r\n", read(file));
    }

    @Test
    public void upgradesAPropertiesValueOverSeveralLines() throws IOException {
        managedThings("gemini:account:home");
        Path file = userdata.resolve("etc/org.openhab.voice.cfg");
        write(file, "defaultHLI = rulehli,\\\n  gemini\ndefaultTTS = gemini\n");

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI = rulehli,\\\n  gemini:home\ndefaultTTS = gemini\n", read(file));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { //
            "voice.cfg             | defaultHLI=gemini", //
            "org.openhab.voice.cfg | defaultHLI = [rulehli, gemini]", //
            "runtime.cfg           | voice:defaultHLI=gemini", //
            "runtime.cfg           | org.openhab.voice : defaultHLI = gemini", //
            "runtime.cfg           | voice:defaultSTT=whisper\\ndefaultHLI=gemini", //
            "ai.cfg                | pid:org.openhab.voice\\ndefaultHLI=gemini", //
            "ai.cfg                | pid: org.openhab.voice\\nvoice:defaultHLI=gemini" })
    public void upgradesAServiceConfiguration(String fileName, String lines) throws IOException {
        managedThings("gemini:account:home");
        Path file = conf.resolve("services").resolve(fileName);
        String content = "%s\r\n# defaultHLI=gemini\r\n\r\ndefaultTTS=gemini".formatted(lines.replace("\\n", "\r\n"));
        write(file, content);

        assertTrue(upgrader.execute(userdata, conf));
        assertTrue(upgrader.execute(userdata, conf));

        assertEquals(content.replaceFirst("gemini", "gemini:home"), read(file));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { //
            "runtime.cfg     | defaultHLI=gemini", //
            "voice.cfg       | audio:defaultSink=x\\ndefaultHLI=gemini", //
            "voice.cfg       | pid:org.openhab.other\\ndefaultHLI=gemini", //
            "ai.cfg          | pid:org.openhab.voice#kitchen\\ndefaultHLI=gemini", //
            "ai.cfg          | pid:org.openhab.voice\\ndefaultHLI=gemini\\naudio:defaultSink=x", //
            "voice.txt       | defaultHLI=gemini", //
            "old/voice.cfg   | defaultHLI=gemini" })
    public void leavesOtherServiceConfigurationsAlone(String fileName, String lines) throws IOException {
        managedThings("gemini:account:home");
        Path file = conf.resolve("services").resolve(fileName);
        String content = lines.replace("\\n", "\n");
        write(file, content);

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals(content, read(file));
    }

    @Test
    public void ignoresCommentsInThingsFiles() throws IOException {
        write(conf.resolve("things/ai.things"), """
                // Thing gemini:account:old1 "Old"
                /* Thing gemini:account:old2
                   Thing gemini:account:old3 "It's old" */
                Thing http:url:x "Not /* a comment" [ baseURL="http://x", quote="\\"//" ] Thing gemini:account:home
                Thing http:url:y 'gemini:account:label // */' // gemini:account:old4
                """);

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI = gemini:home\ndefaultSTT = whisper\n",
                read(userdata.resolve("etc/org.openhab.voice.cfg")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "gemini:account:home:", "\"gemini:account:home\":", "'gemini:account:home':",
            "{ \"a #1\": {}, 'b #2': {}, gemini:account:home: {} }", "gemini:account:home: # gemini:account:old3" })
    public void ignoresCommentsInYamlFiles(String thing) throws IOException {
        write(conf.resolve("yaml/things.yaml"), """
                # gemini:account:old1:
                things:
                  http:url:x:
                    label: Dan's thing # gemini:account:old2: isn't used
                  %s
                """.formatted(thing));

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI = gemini:home\ndefaultSTT = whisper\n",
                read(userdata.resolve("etc/org.openhab.voice.cfg")));
    }

    @Test
    public void readsAndKeepsFilesThatAreNotUtf8() throws IOException {
        Path things = conf.resolve("things/ai.things");
        Files.createDirectories(things.getParent());
        Files.writeString(things, "Thing gemini:account:home \"K\u00fcche\"\n", StandardCharsets.ISO_8859_1);
        Path voice = conf.resolve("services/voice.cfg");
        Files.writeString(voice, "# K\u00fcche\ndefaultHLI=gemini\n", StandardCharsets.ISO_8859_1);

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("# K\u00fcche\ndefaultHLI=gemini:home\n", Files.readString(voice, StandardCharsets.ISO_8859_1));
    }

    @Test
    public void keepsUtf8Text() throws IOException {
        managedThings("gemini:account:home");
        Path voice = conf.resolve("services/voice.cfg");
        write(voice, "# \u00c5\u2028 \u6771\ndefaultHLI=gemini\n");

        assertTrue(upgrader.execute(userdata, conf));

        assertEquals("# \u00c5\u2028 \u6771\ndefaultHLI=gemini:home\n", read(voice));
    }

    @Test
    public void upgradesTheOtherFilesWhenOneIsBroken() throws IOException {
        managedThings("gemini:account:home");
        write(userdata.resolve("jsondb/org.openhab.core.voice.dialog.DialogRegistration.json"), "{ broken");

        assertFalse(upgrader.execute(userdata, conf));

        assertEquals("defaultHLI = gemini:home\ndefaultSTT = whisper\n",
                read(userdata.resolve("etc/org.openhab.voice.cfg")));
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
