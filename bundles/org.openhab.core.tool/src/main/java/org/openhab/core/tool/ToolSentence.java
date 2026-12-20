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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The {@link ToolSentence} class represents a sentence of a {@link Tool}, parsed so it can be matched against
 * requests. See {@link Tool#getSentences}.
 * <p>
 * Words match regardless of case and of punctuation around them. A placeholder such as {@code {station}} matches one
 * or more words. {@code {location}} only matches a name that belongs to exactly one location. Parts in square
 * brackets are optional.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public final class ToolSentence {

    /**
     * The placeholder that only matches the name of a location.
     */
    public static final String LOCATION = "location";

    /** The most words a request can have to match. */
    private static final int MAX_WORDS = 40;

    private static final Pattern EDGE_PUNCTUATION = Pattern.compile("^\\p{P}+|\\p{P}+$");
    private static final Pattern EDGE_PUNCTUATION_EXCEPT_BRACES = Pattern
            .compile("^[\\p{P}&&[^{}]]+|[\\p{P}&&[^{}]]+$");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");
    private static final Pattern PLACEHOLDER_NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9]*");

    private sealed interface Part permits Word, Placeholder, OptionalParts {
    }

    private record Word(String text) implements Part {
    }

    private record Placeholder(String name) implements Part {
    }

    private record OptionalParts(List<Part> parts) implements Part {
    }

    private final String text;
    private final List<Part> parts;
    private final List<String> words;
    private final List<String> requiredWords;
    private final List<String> placeholders;

    private ToolSentence(String text, List<Part> parts) {
        this.text = text;
        this.parts = parts;
        List<String> words = new ArrayList<>();
        List<String> placeholders = new ArrayList<>();
        collect(parts, words, placeholders);
        this.words = List.copyOf(words);
        this.requiredWords = parts.stream().filter(Word.class::isInstance).map(word -> ((Word) word).text()).toList();
        this.placeholders = List.copyOf(placeholders);
    }

    /**
     * Parses a sentence.
     *
     * @param text the sentence, e.g. {@code play {station} [in the {location}]}
     * @return the parsed sentence
     * @throws IllegalArgumentException if the sentence is not valid, e.g. if it has no word outside square brackets
     */
    public static ToolSentence parse(String text) {
        List<Part> parts = new ArrayList<>();
        @Nullable
        List<Part> optional = null;
        List<String> names = new ArrayList<>();
        for (String token : straightenApostrophes(text).replace("[", " [ ").replace("]", " ] ").trim().split("\\s+")) {
            if ("[".equals(token)) {
                if (optional != null) {
                    throw new IllegalArgumentException("square brackets can't be nested");
                }
                optional = new ArrayList<>();
            } else if ("]".equals(token)) {
                if (optional == null || optional.isEmpty()) {
                    throw new IllegalArgumentException("']' needs a matching '[' with words in between");
                }
                parts.add(new OptionalParts(List.copyOf(optional)));
                optional = null;
            } else {
                Part part = parsePart(token, names);
                if (part != null) {
                    (optional != null ? optional : parts).add(part);
                }
            }
        }
        if (optional != null) {
            throw new IllegalArgumentException("'[' is never closed");
        }
        if (parts.stream().noneMatch(Word.class::isInstance)) {
            // It would match almost anything
            throw new IllegalArgumentException("it needs a word outside square brackets");
        }
        checkPlaceholdersApart(parts, false);
        return new ToolSentence(text, List.copyOf(parts));
    }

    /**
     * Returns the sentence as it was written.
     *
     * @return the sentence
     */
    public String getText() {
        return text;
    }

    /**
     * Returns the words of the sentence, including optional ones.
     *
     * @return the words, without placeholders
     */
    public List<String> getWords() {
        return words;
    }

    /**
     * Returns the words of the sentence that are not optional.
     *
     * @return the required words
     */
    public List<String> getRequiredWords() {
        return requiredWords;
    }

    /**
     * Returns the names of the placeholders of the sentence, including optional ones.
     *
     * @return the placeholder names
     */
    public List<String> getPlaceholders() {
        return placeholders;
    }

    /**
     * Matches a request against this sentence.
     * <p>
     * Requests of more than 40 words never match, as the time to match grows quickly with their length.
     *
     * @param text the request as it was said or typed
     * @param locationNames the label and synonyms of each location Item, by Item name; a name of more than one Item is
     *            ignored
     * @return a new map with the words matched by each placeholder, or {@code null} if the request does not match; the
     *         location placeholder holds the name of the location Item
     */
    public @Nullable Map<String, String> match(String text, Map<String, List<String>> locationNames) {
        String request = normalize(text);
        if (request.split(" ").length > MAX_WORDS) {
            return null;
        }
        Map<String, String> locationsByName = placeholders.contains(LOCATION) ? locationsByName(locationNames)
                : Map.of();
        StringBuilder regex = new StringBuilder();
        appendRegex(regex, parts, locationRegex(locationsByName.keySet()));
        // Every part of the expression ends with a space
        Matcher matcher = Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(request + " ");
        if (!matcher.matches()) {
            return null;
        }
        Map<String, String> values = new HashMap<>();
        for (String name : placeholders) {
            String value = matcher.group(name);
            if (value != null && LOCATION.equals(name)) {
                value = locationsByName.get(value);
            }
            if (value != null) {
                values.put(name, value);
            }
        }
        return values;
    }

    /**
     * Returns the location Items by their names as matched. A name of more than one Item is left out.
     */
    private static Map<String, String> locationsByName(Map<String, List<String>> locationNames) {
        Map<String, String> locationsByName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> shared = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        locationNames.forEach((itemName, names) -> {
            for (String name : names) {
                String normalized = normalize(name);
                if (normalized.isEmpty()) {
                    continue;
                }
                String other = locationsByName.putIfAbsent(normalized, itemName);
                if (other != null && !other.equals(itemName)) {
                    shared.add(normalized);
                }
            }
        });
        // A name shared by two locations could mean either of them
        shared.forEach(locationsByName::remove);
        return locationsByName;
    }

    /**
     * Removes punctuation around words and extra spaces.
     */
    private static String normalize(String text) {
        return Arrays.stream(straightenApostrophes(text).trim().split("\\s+"))
                .map(word -> EDGE_PUNCTUATION.matcher(word).replaceAll("")).filter(word -> !word.isEmpty())
                .collect(Collectors.joining(" "));
    }

    /**
     * Replaces curly apostrophes, which some speech-to-text services write, with straight ones.
     */
    private static String straightenApostrophes(String text) {
        return text.replace('‘', '\'').replace('’', '\'');
    }

    private static String locationRegex(Collection<String> locationNames) {
        if (locationNames.isEmpty()) {
            return "(?!)";
        }
        return locationNames.stream().sorted(Comparator.comparingInt(String::length).reversed()).map(Pattern::quote)
                .collect(Collectors.joining("|"));
    }

    private static @Nullable Part parsePart(String token, List<String> names) {
        String trimmed = EDGE_PUNCTUATION_EXCEPT_BRACES.matcher(token).replaceAll("");
        if (trimmed.isEmpty()) {
            return null;
        }
        Matcher placeholder = PLACEHOLDER.matcher(trimmed);
        if (placeholder.matches()) {
            String name = placeholder.group(1);
            if (!PLACEHOLDER_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException(
                        "placeholder name '" + name + "' must be a letter followed by letters or digits");
            }
            if (names.contains(name)) {
                throw new IllegalArgumentException("placeholder '" + name + "' is used twice");
            }
            names.add(name);
            return new Placeholder(name);
        }
        if (trimmed.contains("{") || trimmed.contains("}")) {
            throw new IllegalArgumentException("'" + token + "' is not a valid placeholder");
        }
        return new Word(trimmed);
    }

    /**
     * Checks that every two placeholders have a word between them, whether or not the optional parts are present.
     *
     * @return {@code true} if the last part can be a placeholder
     */
    private static boolean checkPlaceholdersApart(List<Part> parts, boolean afterPlaceholder) {
        boolean lastCanBePlaceholder = afterPlaceholder;
        for (Part part : parts) {
            switch (part) {
                case Word word -> lastCanBePlaceholder = false;
                case Placeholder placeholder -> {
                    if (lastCanBePlaceholder) {
                        throw new IllegalArgumentException(
                                "placeholder '" + placeholder.name() + "' needs a word before it");
                    }
                    lastCanBePlaceholder = true;
                }
                case OptionalParts optional ->
                    lastCanBePlaceholder |= checkPlaceholdersApart(optional.parts(), lastCanBePlaceholder);
            }
        }
        return lastCanBePlaceholder;
    }

    private static void collect(List<Part> parts, List<String> words, List<String> placeholders) {
        for (Part part : parts) {
            switch (part) {
                case Word word -> words.add(word.text());
                case Placeholder placeholder -> placeholders.add(placeholder.name());
                case OptionalParts optional -> collect(optional.parts(), words, placeholders);
            }
        }
    }

    private static void appendRegex(StringBuilder regex, List<Part> parts, String locationRegex) {
        for (Part part : parts) {
            switch (part) {
                case Word word -> regex.append(Pattern.quote(word.text())).append(' ');
                case Placeholder placeholder -> regex.append("(?<").append(placeholder.name()).append('>')
                        .append(LOCATION.equals(placeholder.name()) ? locationRegex : ".+?").append(") ");
                case OptionalParts optional -> {
                    regex.append("(?:");
                    appendRegex(regex, optional.parts(), locationRegex);
                    regex.append(")?");
                }
            }
        }
    }
}
