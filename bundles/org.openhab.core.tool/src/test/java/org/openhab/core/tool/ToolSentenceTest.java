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

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests for {@link ToolSentence}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolSentenceTest {

    private static final Map<String, List<String>> LOCATIONS = Map.of("Kitchen", List.of("Kitchen"), "LivingRoom",
            List.of("Living Room", "lounge"));

    @Test
    public void matchesWordsRegardlessOfCaseAndPunctuation() {
        ToolSentence sentence = ToolSentence.parse("What's the weather?");

        assertEquals(Map.of(), match(sentence, "what's the WEATHER"));
        assertEquals(Map.of(), match(sentence, "  What's,  the weather.  "));
        assertNull(match(sentence, "what's the weather like"));
    }

    @Test
    public void treatsCurlyApostrophesAsStraightOnes() {
        assertNotNull(match(ToolSentence.parse("what's the time"), "What’s the time?"));
        assertNotNull(match(ToolSentence.parse("what’s the time"), "what's the time"));
    }

    @Test
    public void passesPlaceholderWordsAsSaid() {
        ToolSentence sentence = ToolSentence.parse("play {station}");

        assertEquals(Map.of("station", "Morning Jazz"), match(sentence, "Play Morning Jazz!"));
    }

    @Test
    public void passesTheItemNameOfAnOptionalLocation() {
        ToolSentence sentence = ToolSentence.parse("play {station} [in the {location}]");

        assertEquals(Map.of("station", "Top Hits", "location", "LivingRoom"),
                match(sentence, "play Top Hits in the living room"));
        assertEquals(Map.of("station", "Top Hits", "location", "LivingRoom"),
                match(sentence, "play Top Hits in the Lounge"));
        assertEquals(Map.of("station", "Top Hits"), match(sentence, "play Top Hits"));
    }

    @Test
    public void onlyMatchesKnownLocations() {
        ToolSentence sentence = ToolSentence.parse("play {station} [in the {location}]");

        assertEquals(Map.of("station", "Panic in the Streets"), match(sentence, "play Panic in the Streets"));
    }

    @Test
    public void ignoresLocationNamesOfMoreThanOneItem() {
        ToolSentence sentence = ToolSentence.parse("warm up the {location}");
        Map<String, List<String>> locations = Map.of("UpstairsBathroom", List.of("Bathroom"), "DownstairsBathroom",
                List.of("bathroom."), "Kitchen", List.of("Kitchen", "kitchen"));

        assertNull(sentence.match("warm up the bathroom", locations));
        assertEquals(Map.of("location", "Kitchen"), sentence.match("warm up the kitchen", locations));
    }

    @Test
    public void ignoresANameSharedByTwoItemsWhenOneOfThemAlsoHasItAsASynonym() {
        ToolSentence sentence = ToolSentence.parse("warm up the {location}");
        Map<String, List<String>> locations = new LinkedHashMap<>();
        locations.put("UpstairsBathroom", List.of("Bathroom"));
        locations.put("DownstairsBathroom", List.of("Bathroom", "bathroom", "guest bath"));

        assertNull(sentence.match("warm up the bathroom", locations));
        assertEquals(Map.of("location", "DownstairsBathroom"), sentence.match("warm up the guest bath", locations));
    }

    @Test
    public void doesNotMatchLongRequests() {
        ToolSentence sentence = ToolSentence.parse("set {a} to {b} in {c} for {d}");
        // 40 words in all
        assertNotNull(match(sentence, "set " + "word ".repeat(33) + "to x in y for z"));
        // Without the limit this takes seconds
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertNull(match(sentence, "set " + "word ".repeat(200) + "to x in y for z")));
    }

    @Test
    public void doesNotMatchARequiredLocationWithoutLocations() {
        ToolSentence sentence = ToolSentence.parse("warm up the {location}");

        assertEquals(Map.of("location", "Kitchen"), match(sentence, "warm up the kitchen"));
        assertNull(sentence.match("warm up the kitchen", Map.of()));
    }

    @Test
    public void matchesOptionalWordsAtTheStart() {
        ToolSentence sentence = ToolSentence.parse("[please] [now] turn on {thing}");

        assertNotNull(match(sentence, "turn on the fan"));
        assertNotNull(match(sentence, "please turn on the fan"));
        assertNotNull(match(sentence, "now turn on the fan"));
        assertNotNull(match(sentence, "please now turn on the fan"));
    }

    @Test
    public void describesItsWordsAndPlaceholders() {
        ToolSentence sentence = ToolSentence.parse("play {station} [in the {location}]");

        assertEquals("play {station} [in the {location}]", sentence.getText());
        assertEquals(List.of("play", "in", "the"), sentence.getWords());
        assertEquals(List.of("play"), sentence.getRequiredWords());
        assertEquals(List.of("station", "location"), sentence.getPlaceholders());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "{station}", "[play] {station}", "play {a} {b}", "play {a} [{b}]",
            "play {a} [the] {b}", "play {1st}", "play {a} and {a}", "play [in [the]]", "play [in", "play in]",
            "play []", "play {a}b" })
    public void rejectsInvalidSentences(String sentence) {
        assertThrows(IllegalArgumentException.class, () -> ToolSentence.parse(sentence));
    }

    @Test
    public void allowsAPlaceholderInsideOptionalWords() {
        assertDoesNotThrow(() -> ToolSentence.parse("play {a} [in the {location}]"));
    }

    private @Nullable Map<String, String> match(ToolSentence sentence, String text) {
        return sentence.match(text, LOCATIONS);
    }
}
