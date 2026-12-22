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

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.tools.Upgrader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * The {@link GeminiInterpreterIdUpgrader} points the default interpreter and the dialog registrations from the
 * interpreter id {@code gemini} to {@code gemini:<thingId>}. Since 5.4 the Gemini add-on registers one interpreter
 * per Thing instead of one shared interpreter, so this is only done when there is exactly one Gemini Thing.
 * <p>
 * It knows the add-on's old interpreter id and Thing type, which is acceptable in migration code only.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class GeminiInterpreterIdUpgrader implements Upgrader {

    private static final String TARGET_VERSION = "5.4.0";
    private static final String OLD_ID = "gemini";
    private static final String NEW_ID_PREFIX = "gemini:";
    private static final String THING_UID_PREFIX = "gemini:account:";
    private static final Pattern THING_UID = Pattern.compile("(?<![\\w:-])gemini:account:([A-Za-z0-9_-]+)");
    // The old id as a whole list entry, not as part of another id such as gemini:other.
    private static final Pattern OLD_ID_ENTRY = Pattern.compile("(?<![\\w:.-])gemini(?![\\w:.-])");
    private static final String DEFAULT_HLI = "defaultHLI";
    private static final String VOICE_PID = "org.openhab.voice";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Logger logger = LoggerFactory.getLogger(GeminiInterpreterIdUpgrader.class);

    @Override
    public String getName() {
        return "geminiInterpreterId";
    }

    @Override
    public String getDescription() {
        return "Point the default interpreter and dialog registrations from 'gemini' to the interpreter of the only "
                + "Gemini Thing";
    }

    @Override
    public @Nullable String getTargetVersion() {
        return TARGET_VERSION;
    }

    @Override
    public boolean execute(@Nullable Path userdataPath, @Nullable Path confPath) {
        if (userdataPath == null) {
            logger.error("{} skipped: no userdata directory found.", getName());
            return false;
        }
        Set<String> thingIds;
        try {
            thingIds = geminiThingIds(userdataPath, confPath);
        } catch (IOException | JsonParseException e) {
            logger.error("{} failed: cannot read the Things: {}", getName(), e.getMessage());
            return false;
        }
        if (thingIds.isEmpty()) {
            logger.info("{} skipped: no Gemini Thing found.", getName());
            return true;
        }
        if (thingIds.size() > 1) {
            logger.warn(
                    "{} skipped: found several Gemini Things ({}). Each has its own interpreter now; where "
                            + "'gemini' is set as interpreter, set 'gemini:<thing id>' of the one you want.",
                    getName(), thingIds);
            return true;
        }
        String newId = NEW_ID_PREFIX + thingIds.iterator().next();

        boolean success = true;
        try {
            upgradeDialogRegistrations(userdataPath, newId);
            upgradeConfigFile(userdataPath.resolve(Path.of("config", "org", "openhab", "voice.config")), DEFAULT_HLI,
                    newId);
            upgradeConfigFile(userdataPath.resolve(Path.of("etc", VOICE_PID + ".cfg")), DEFAULT_HLI, newId);
            if (confPath != null) {
                for (Path file : files(confPath.resolve("services"), ".cfg")) {
                    upgradeConfigFile(file, VOICE_PID + ":" + DEFAULT_HLI, newId);
                }
            }
        } catch (IOException | JsonParseException e) {
            logger.error("{} failed: {}", getName(), e.getMessage());
            success = false;
        }
        return success;
    }

    private Set<String> geminiThingIds(Path userdataPath, @Nullable Path confPath) throws IOException {
        Set<String> ids = new TreeSet<>();
        Path things = userdataPath.resolve(Path.of("jsondb", "org.openhab.core.thing.Thing.json"));
        if (Files.exists(things)) {
            for (String uid : readJson(things).keySet()) {
                if (uid.startsWith(THING_UID_PREFIX)) {
                    ids.add(uid.substring(THING_UID_PREFIX.length()));
                }
            }
        }
        if (confPath != null) {
            List<Path> files = new ArrayList<>(files(confPath.resolve("things"), ".things"));
            files.addAll(files(confPath.resolve("yaml"), ".yaml"));
            files.addAll(files(confPath.resolve("yaml"), ".yml"));
            for (Path file : files) {
                Matcher matcher = THING_UID.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    ids.add(matcher.group(1));
                }
            }
        }
        return ids;
    }

    private void upgradeDialogRegistrations(Path userdataPath, String newId) throws IOException {
        Path path = userdataPath.resolve(Path.of("jsondb", "org.openhab.core.voice.dialog.DialogRegistration.json"));
        if (Files.notExists(path)) {
            return;
        }
        JsonObject storage = readJson(path);
        boolean changed = false;
        for (String key : storage.keySet()) {
            JsonElement entry = storage.get(key);
            JsonElement value = entry.isJsonObject() ? entry.getAsJsonObject().get("value") : null;
            JsonElement hliIds = value != null && value.isJsonObject() ? value.getAsJsonObject().get("hliIds") : null;
            if (hliIds == null || !hliIds.isJsonArray()) {
                continue;
            }
            JsonArray ids = hliIds.getAsJsonArray();
            for (int i = 0; i < ids.size(); i++) {
                if (ids.get(i).isJsonPrimitive() && OLD_ID.equals(ids.get(i).getAsString())) {
                    ids.set(i, new JsonPrimitive(newId));
                    changed = true;
                    logger.info("Dialog registration '{}' now uses the interpreter '{}'", key, newId);
                }
            }
        }
        if (changed) {
            Files.writeString(path, GSON.toJson(storage), StandardCharsets.UTF_8);
        }
    }

    /**
     * Replaces the old id in the value of a {@code key=value} line, whatever the file quotes or lists the value with.
     */
    private void upgradeConfigFile(Path path, String key, String newId) throws IOException {
        if (Files.notExists(path)) {
            return;
        }
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        boolean changed = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int separator = line.indexOf('=');
            if (separator < 0 || !line.substring(0, separator).trim().equals(key)) {
                continue;
            }
            String value = line.substring(separator + 1);
            String newValue = OLD_ID_ENTRY.matcher(value).replaceAll(Matcher.quoteReplacement(newId));
            if (!newValue.equals(value)) {
                lines.set(i, line.substring(0, separator + 1) + newValue);
                changed = true;
            }
        }
        if (changed) {
            Files.write(path, lines, StandardCharsets.UTF_8);
            logger.info("The default interpreter in '{}' is now '{}'", path, newId);
        }
    }

    private static JsonObject readJson(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonElement json = JsonParser.parseReader(reader);
            if (!json.isJsonObject()) {
                throw new JsonParseException("Not a JSON object: " + path);
            }
            return json.getAsJsonObject();
        }
    }

    private static List<Path> files(Path directory, String extension) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile).filter(file -> file.getFileName().toString().endsWith(extension))
                    .sorted().toList();
        }
    }
}
