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
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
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
    private static final String PID_NAMESPACE = "org.openhab.";
    private static final String VOICE_PID = PID_NAMESPACE + "voice";
    private static final String PID_MARKER = "pid:";
    private static final String VOICE_CONFIG_KEY = "^[ \\t]*" + DEFAULT_HLI + "[ \\t]*";
    private static final String QUOTED = "\"[^\"\\\\]*+(?:\\\\[\\s\\S][^\"\\\\]*+)*+\"";
    // Felix writes a string, or an array in [] or a collection in () with one string per line.
    private static final Pattern FELIX_ENTRY = Pattern.compile(VOICE_CONFIG_KEY + "=[ \\t]*[A-Za-z]?(?:" + QUOTED
            + "|[\\[(][^\"\\])]*+(?:" + QUOTED + "[^\"\\])]*+)*+[\\])])", Pattern.MULTILINE | Pattern.UNIX_LINES);
    // A properties value goes on in the next line after a backslash.
    private static final Pattern PROPERTIES_ENTRY = Pattern.compile(
            VOICE_CONFIG_KEY + "[=:][^\\r\\n\\\\]*+(?:\\\\(?:\\r\\n|[\\s\\S])[^\\r\\n\\\\]*+)*+",
            Pattern.MULTILINE | Pattern.UNIX_LINES);
    private static final Pattern LINE_START = Pattern.compile("(?<=\\n)|(?<=\\r)(?!\\n)");
    private static final Pattern THINGS_STRING_OR_COMMENT = Pattern
            .compile(QUOTED + "|'[^'\\\\]*+(?:\\\\[\\s\\S][^'\\\\]*+)*+'|/\\*[\\s\\S]*?\\*/|//[^\\r\\n]*+");
    // Strings are matched first so that a # inside them does not start a comment.
    private static final Pattern YAML_STRING_OR_COMMENT = Pattern.compile(
            "((?<![^\\s\\[{,])(?:\"(?:[^\"\\\\\\r\\n]|\\\\[^\\r\\n])*+\"|'[^'\\r\\n]*+'))|(?<!\\S)#[^\\r\\n]*+");
    // Everything searched for is ASCII. This charset keeps all other bytes as they are, whatever the file uses.
    private static final Charset TEXT_CHARSET = StandardCharsets.ISO_8859_1;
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

        boolean success = upgradeFile(
                userdataPath.resolve(Path.of("jsondb", "org.openhab.core.voice.dialog.DialogRegistration.json")),
                file -> upgradeDialogRegistrations(file, newId));
        success &= upgradeConfigFile(userdataPath.resolve(Path.of("config", "org", "openhab", "voice.config")),
                content -> replaceInEntries(FELIX_ENTRY, content, newId), newId);
        success &= upgradeConfigFile(userdataPath.resolve(Path.of("etc", VOICE_PID + ".cfg")),
                content -> replaceInEntries(PROPERTIES_ENTRY, content, newId), newId);
        if (confPath != null) {
            try {
                for (Path file : files(confPath.resolve("services"), 1, ".cfg")) {
                    success &= upgradeConfigFile(file,
                            content -> upgradeServiceConfig(file.getFileName().toString(), content, newId), newId);
                }
            } catch (IOException e) {
                logger.error("{} failed: cannot list the service configurations: {}", getName(), e.getMessage());
                success = false;
            }
        }
        return success;
    }

    private Set<String> geminiThingIds(Path userdataPath, @Nullable Path confPath) throws IOException {
        Set<String> ids = new TreeSet<>();
        Path things = userdataPath.resolve(Path.of("jsondb", "org.openhab.core.thing.Thing.json"));
        if (Files.exists(things)) {
            for (String uid : readJson(things, TEXT_CHARSET).keySet()) {
                if (uid.startsWith(THING_UID_PREFIX)) {
                    ids.add(uid.substring(THING_UID_PREFIX.length()));
                }
            }
        }
        if (confPath != null) {
            for (Path file : files(confPath.resolve("things"), Integer.MAX_VALUE, ".things")) {
                addThingIds(THINGS_STRING_OR_COMMENT.matcher(Files.readString(file, TEXT_CHARSET)).replaceAll(" "),
                        ids);
            }
            for (Path file : files(confPath.resolve("yaml"), Integer.MAX_VALUE, ".yaml", ".yml")) {
                addThingIds(YAML_STRING_OR_COMMENT.matcher(Files.readString(file, TEXT_CHARSET)).replaceAll("$1"), ids);
            }
        }
        return ids;
    }

    private static void addThingIds(String content, Set<String> ids) {
        Matcher matcher = THING_UID.matcher(content);
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
    }

    /**
     * Upgrades one file, so that a file that cannot be read or written does not keep the others from being upgraded.
     */
    private boolean upgradeFile(Path path, FileUpgrade upgrade) {
        if (Files.notExists(path)) {
            return true;
        }
        try {
            upgrade.run(path);
            return true;
        } catch (IOException | JsonParseException e) {
            logger.error("{} failed for '{}': {}", getName(), path, e.toString());
            return false;
        }
    }

    private void upgradeDialogRegistrations(Path path, String newId) throws IOException {
        JsonObject storage = readJson(path, StandardCharsets.UTF_8);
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

    private boolean upgradeConfigFile(Path path, UnaryOperator<String> upgrade, String newId) {
        return upgradeFile(path, file -> {
            String content = Files.readString(file, TEXT_CHARSET);
            String newContent = upgrade.apply(content);
            if (!newContent.equals(content)) {
                Files.writeString(file, newContent, TEXT_CHARSET);
                logger.info("The default interpreter in '{}' is now '{}'", file, newId);
            }
        });
    }

    private static String replaceInEntries(Pattern entry, String content, String newId) {
        return entry.matcher(content).replaceAll(match -> Matcher.quoteReplacement(replaceOldId(match.group(), newId)));
    }

    private static String replaceOldId(String value, String newId) {
        return OLD_ID_ENTRY.matcher(value).replaceAll(Matcher.quoteReplacement(newId));
    }

    /**
     * Replaces the old id in a file of the services folder. The rules for the PID of a line are those of
     * {@code ConfigDispatcher}: it comes from the file name, from a {@code pid:} marker in the first line, or from a
     * prefix of the key, which also applies to the lines after it.
     */
    private static String upgradeServiceConfig(String fileName, String content, String newId) {
        String[] lines = LINE_START.split(content);
        String pid = fullPid(fileName.substring(0, fileName.lastIndexOf('.')));
        boolean exclusive = false;
        if (lines[0].startsWith(PID_MARKER)) {
            pid = lines[0].substring(PID_MARKER.length()).trim();
            // With a context after the # it is the PID of another configuration
            exclusive = !pid.contains("#");
        }
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int separator = line.indexOf('=');
            if (separator < 0 || line.trim().startsWith("#") || (i == 0 && line.startsWith(PID_MARKER))) {
                continue;
            }
            String key = line.substring(0, separator);
            int pidEnd = key.indexOf(':');
            if (pidEnd >= 0) {
                String linePid = fullPid(key.substring(0, pidEnd).trim());
                if (exclusive && !linePid.equals(pid)) {
                    // The dispatcher ignores such a file
                    return content;
                }
                pid = linePid;
                key = key.substring(pidEnd + 1);
            }
            if (VOICE_PID.equals(pid) && DEFAULT_HLI.equals(key.trim())) {
                lines[i] = line.substring(0, separator) + replaceOldId(line.substring(separator), newId);
            }
        }
        return String.join("", lines);
    }

    private static String fullPid(String pid) {
        return pid.contains(".") ? pid : PID_NAMESPACE + pid;
    }

    private static JsonObject readJson(Path path, Charset charset) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, charset)) {
            JsonElement json = JsonParser.parseReader(reader);
            if (!json.isJsonObject()) {
                throw new JsonParseException("Not a JSON object: " + path);
            }
            return json.getAsJsonObject();
        }
    }

    private static List<Path> files(Path directory, int depth, String... extensions) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(directory, depth, FileVisitOption.FOLLOW_LINKS)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> Stream.of(extensions).anyMatch(file.getFileName().toString()::endsWith)).sorted()
                    .toList();
        } catch (UncheckedIOException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    @FunctionalInterface
    private interface FileUpgrade {
        void run(Path path) throws IOException;
    }
}
