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
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link ToolSchemas}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class ToolSchemasTest {

    private static final ToolInput TIMES = ToolInput.list("times", "Times",
            new ToolInput("item", ToolInputType.STRING, "A time", true), false);
    private static final ToolInput TRIGGER = ToolInput.object("trigger", "Trigger",
            List.of(new ToolInput("type", ToolInputType.STRING, "Trigger type", true), TIMES), true);
    private static final List<ToolInput> INPUTS = List.of(
            new ToolInput("item", ToolInputType.STRING, "Item name", true),
            ToolInput.choice("mode", "Mode", List.of("heat", "cool"), false),
            new ToolInput("level", ToolInputType.NUMBER, "Level", false),
            new ToolInput("count", ToolInputType.INTEGER, "Count", false),
            new ToolInput("force", ToolInputType.BOOLEAN, "", false),
            ToolInput.list("tags", "Tags", new ToolInput("item", ToolInputType.STRING, "", true), false), TRIGGER);

    @Test
    public void toJsonSchemaDescribesEveryInput() {
        Map<String, Object> schema = ToolSchemas.toJsonSchema(INPUTS);

        assertThat(schema.get("type"), is("object"));
        assertThat(schema.get("required"), is(List.of("item", "trigger")));
        Map<?, ?> properties = (Map<?, ?>) Objects.requireNonNull(schema.get("properties"));
        assertThat(properties.keySet(), contains("item", "mode", "level", "count", "force", "tags", "trigger"));
        assertThat(properties.get("item"), is(Map.of("type", "string", "description", "Item name")));
        assertThat(properties.get("mode"),
                is(Map.of("type", "string", "enum", List.of("heat", "cool"), "description", "Mode")));
        assertThat(properties.get("force"), is(Map.of("type", "boolean")));
        assertThat(properties.get("tags"),
                is(Map.of("type", "array", "items", Map.of("type", "string"), "description", "Tags")));
        Map<?, ?> trigger = (Map<?, ?>) Objects.requireNonNull(properties.get("trigger"));
        assertThat(trigger.get("type"), is("object"));
        assertThat(trigger.get("description"), is("Trigger"));
        assertThat(trigger.get("required"), is(List.of("type")));
    }

    @Test
    public void fromJsonSchemaReadsBackWhatToJsonSchemaWrites() {
        assertThat(ToolSchemas.fromJsonSchema(ToolSchemas.toJsonSchema(INPUTS)), is(INPUTS));
    }

    @Test
    public void fromJsonSchemaTurnsUnknownTypesIntoText() {
        Map<String, Object> schema = Map.of("type", "object", "properties",
                Map.of("value", Map.of("anyOf", List.of(Map.of("type", "string"), Map.of("type", "number"))), //
                        "maybe", Map.of("type", List.of("null", "integer"), "title", "Maybe")));

        List<ToolInput> inputs = ToolSchemas.fromJsonSchema(schema);

        assertThat(inputs, containsInAnyOrder(new ToolInput("value", ToolInputType.STRING, "", false),
                new ToolInput("maybe", ToolInputType.INTEGER, "Maybe", false)));
    }

    @Test
    public void fromJsonSchemaReadsPydanticStyleSchemas() {
        // As written by Pydantic for a nested model, an Optional[int] and a dict[str, str]
        Map<String, Object> room = Map.of("type", "object", "title", "Room", "properties",
                Map.of("name", Map.of("type", "string")), "required", List.of("name"));
        Map<String, Object> schema = Map.of("type", "object", "$defs", Map.of("Room", room), "properties",
                Map.of("room", Map.of("$ref", "#/$defs/Room", "description", "The room"), //
                        "level", Map.of("anyOf", List.of(Map.of("type", "integer"), Map.of("type", "null")), //
                                "title", "Level"), //
                        "labels", Map.of("type", "object", "additionalProperties", Map.of("type", "string"))),
                "required", List.of("room"));

        List<ToolInput> inputs = ToolSchemas.fromJsonSchema(schema);

        assertThat(inputs, containsInAnyOrder(
                ToolInput.object("room", "The room", List.of(new ToolInput("name", ToolInputType.STRING, "", true)),
                        true),
                new ToolInput("level", ToolInputType.INTEGER, "Level", false),
                ToolInput.object("labels", "", List.of(), false)));
    }

    @Test
    public void fromJsonSchemaStopsAtReferencesToThemselves() {
        Map<String, Object> schema = Map.of("type", "object", "$defs",
                Map.of("Node", Map.of("type", "object", "properties", Map.of("next", Map.of("$ref", "#/$defs/Node")))),
                "properties", Map.of("node", Map.of("$ref", "#/$defs/Node"), "loop", Map.of("$ref", "#/$defs/Loop")),
                "definitions", Map.of());

        List<ToolInput> inputs = ToolSchemas.fromJsonSchema(schema);

        assertThat(inputs.stream().map(ToolInput::name).toList(), containsInAnyOrder("node", "loop"));
    }

    @Test
    public void fromJsonSchemaExpandsAReferenceToItselfOnlyOnce() {
        Map<String, Object> children = new HashMap<>();
        for (int i = 0; i < 10; i++) {
            children.put("child" + i, Map.of("$ref", "#/$defs/Node"));
        }
        children.put("list", Map.of("type", "array", "items", Map.of("$ref", "#/$defs/Node")));
        Map<String, Object> schema = Map.of("type", "object", "$defs",
                Map.of("Node", Map.of("type", "object", "properties", children)), "properties",
                Map.of("first", Map.of("$ref", "#/$defs/Node"), "second", Map.of("$ref", "#/$defs/Node")));

        List<ToolInput> inputs = assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> ToolSchemas.fromJsonSchema(schema));

        assertThat(inputs, hasSize(2));
        for (ToolInput input : inputs) {
            assertThat(input.fields(), hasSize(11));
            assertThat(input.fields(), hasItems(ToolInput.object("child0", "", List.of(), false),
                    ToolInput.list("list", "", ToolInput.object("item", "", List.of(), true), false)));
        }
    }

    @Test
    public void fromJsonSchemaLimitsTheNumberOfInputs() {
        // Ten levels that each refer to the next one ten times
        Map<String, Object> definitions = new HashMap<>();
        for (int level = 0; level < 10; level++) {
            Map<String, Object> properties = new HashMap<>();
            for (int i = 0; i < 10; i++) {
                properties.put("p" + i, Map.of("$ref", "#/$defs/L" + (level + 1)));
            }
            definitions.put("L" + level, Map.of("type", "object", "properties", properties));
        }
        definitions.put("L10", Map.of("type", "string"));
        Map<String, Object> schema = Map.of("type", "object", "$defs", definitions, "properties",
                Map.of("a", Map.of("$ref", "#/$defs/L0"), "b", Map.of("type", "integer")));

        List<ToolInput> inputs = assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> ToolSchemas.fromJsonSchema(schema));

        assertThat(inputs.stream().map(ToolInput::name).toList(), containsInAnyOrder("a", "b"));
        assertThat(count(inputs), is(both(greaterThan(900)).and(lessThanOrEqualTo(1000))));
    }

    @Test
    public void fromJsonSchemaLimitsTheNumberOfOptions() {
        Map<String, Object> properties = new HashMap<>();
        for (int i = 0; i < 100; i++) {
            properties.put("p" + i, Map.of("$ref", "#/$defs/Choice"));
        }
        Map<String, Object> schema = Map.of("type", "object", "$defs",
                Map.of("Choice", Map.of("type", "string", "enum", Collections.nCopies(1000, "a"))), "properties",
                properties);

        List<ToolInput> inputs = ToolSchemas.fromJsonSchema(schema);

        assertThat(inputs, hasSize(100));
        assertThat(inputs.stream().mapToInt(input -> input.options().size()).sum(), is(10_000));
    }

    private static int count(List<ToolInput> inputs) {
        return inputs.stream().mapToInt(input -> 1 + count(input.fields())).sum();
    }

    @Test
    public void objectWithoutFieldsIsWrittenAsFreeFormObject() {
        assertThat(ToolSchemas.toJsonSchema(ToolInput.object("labels", "Labels", List.of(), false)),
                is(Map.of("type", "object", "additionalProperties", true, "description", "Labels")));
    }

    @Test
    public void fromJsonSchemaWithoutPropertiesHasNoInputs() {
        assertThat(ToolSchemas.fromJsonSchema(Map.of("type", "object")), is(empty()));
    }
}
