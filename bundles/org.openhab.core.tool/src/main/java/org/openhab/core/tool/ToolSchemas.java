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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * Utility class to convert {@link ToolInput}s to and from JSON Schema, as used by model APIs and MCP. Schemas are
 * represented as plain maps and lists; JSON serialization is left to the caller.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public final class ToolSchemas {

    private static final int MAX_DEPTH = 10;
    private static final int MAX_INPUTS = 1000;
    private static final int MAX_OPTIONS = 10_000;

    private ToolSchemas() {
    }

    /**
     * Converts the inputs of a tool into a JSON Schema object with one property per input.
     *
     * @param inputs the tool inputs
     * @return a schema of type {@code object}
     */
    public static Map<String, Object> toJsonSchema(List<ToolInput> inputs) {
        return objectSchema(inputs, null);
    }

    /**
     * Converts a single input into JSON Schema.
     *
     * @param input the input
     * @return the schema of the input
     */
    public static Map<String, Object> toJsonSchema(ToolInput input) {
        Map<String, Object> schema = switch (input.type()) {
            case OBJECT ->
                input.fields().isEmpty() ? freeFormObjectSchema() : objectSchema(input.fields(), input.description());
            case LIST -> {
                Map<String, Object> list = new LinkedHashMap<>();
                list.put("type", "array");
                ToolInput items = input.items();
                if (items != null) {
                    list.put("items", toJsonSchema(items));
                }
                yield list;
            }
            default -> {
                Map<String, Object> single = new LinkedHashMap<>();
                single.put("type", jsonType(input.type()));
                if (!input.options().isEmpty()) {
                    single.put("enum", input.options());
                }
                yield single;
            }
        };
        if (!input.description().isBlank() && !schema.containsKey("description")) {
            schema.put("description", input.description());
        }
        return schema;
    }

    /**
     * Converts a JSON Schema object, e.g. the input schema of an MCP tool, into tool inputs.
     * <p>
     * Local references such as {@code #/$defs/Room} are resolved, and an {@code anyOf} or {@code oneOf} with a single
     * branch other than {@code null} is replaced by that branch. For a type list such as {@code ["string", "null"]},
     * the first type other than {@code null} is used. An object without properties becomes an
     * {@link ToolInputType#OBJECT} input without fields, which accepts any keys. Other schemas without a matching
     * {@link ToolInputType} are converted to {@link ToolInputType#STRING} inputs.
     * <p>
     * A reference inside the schema it refers to becomes an object without fields. So do nested objects once the
     * schema has about {@value #MAX_INPUTS} inputs; any further properties of the schema itself are left out.
     * Allowed values are left out once the schema has {@value #MAX_OPTIONS} of them.
     *
     * @param schema a schema of type {@code object}
     * @return one input per property, in property order
     */
    public static List<ToolInput> fromJsonSchema(Map<String, Object> schema) {
        Expansion expansion = new Expansion(schema);
        return fields(resolve(schema, expansion), expansion, 0);
    }

    private static List<ToolInput> fields(Map<?, ?> schema, Expansion expansion, int depth) {
        List<ToolInput> inputs = new ArrayList<>();
        List<?> required = schema.get("required") instanceof List<?> list ? list : List.of();
        if (schema.get("properties") instanceof Map<?, ?> properties) {
            // Counted before going deeper, so that one nested object cannot use up the inputs of its siblings
            int count = Math.min(properties.size(), expansion.remaining);
            expansion.remaining -= count;
            for (Map.Entry<?, ?> property : properties.entrySet()) {
                if (inputs.size() == count) {
                    break;
                }
                String name = String.valueOf(property.getKey());
                Map<?, ?> propertySchema = property.getValue() instanceof Map<?, ?> map ? map : Map.of();
                inputs.add(fromJsonSchema(name, propertySchema, required.contains(name), expansion, depth + 1));
            }
        }
        return inputs;
    }

    private static ToolInput fromJsonSchema(String name, Map<?, ?> declared, boolean required, Expansion expansion,
            int depth) {
        Set<String> outerReferences = Set.copyOf(expansion.references);
        try {
            return expand(name, declared, required, expansion, depth);
        } finally {
            expansion.references.retainAll(outerReferences);
        }
    }

    private static ToolInput expand(String name, Map<?, ?> declared, boolean required, Expansion expansion, int depth) {
        Map<?, ?> schema = resolve(declared, expansion);
        String description = description(declared);
        if (description.isEmpty()) {
            description = description(schema);
        }
        return switch (schemaType(schema)) {
            case "boolean" -> new ToolInput(name, ToolInputType.BOOLEAN, description, required);
            case "number" -> new ToolInput(name, ToolInputType.NUMBER, description, required);
            case "integer" -> new ToolInput(name, ToolInputType.INTEGER, description, required);
            case "array" -> {
                Map<?, ?> items = schema.get("items") instanceof Map<?, ?> map && depth < MAX_DEPTH ? map : Map.of();
                expansion.remaining--;
                yield ToolInput.list(name, description, fromJsonSchema("item", items, true, expansion, depth + 1),
                        required);
            }
            case "object" -> {
                // An object with only some of its fields would not accept the others, so it gets all or none
                boolean expandFields = depth < MAX_DEPTH && (!(schema.get("properties") instanceof Map<?, ?> properties)
                        || properties.size() <= expansion.remaining);
                yield ToolInput.object(name, description, expandFields ? fields(schema, expansion, depth) : List.of(),
                        required);
            }
            default -> {
                List<String> options = new ArrayList<>();
                if (schema.get("enum") instanceof List<?> values && values.size() <= expansion.remainingOptions) {
                    expansion.remainingOptions -= values.size();
                    values.stream().filter(v -> v != null).map(String::valueOf).forEach(options::add);
                }
                yield ToolInput.choice(name, description, options, required);
            }
        };
    }

    private static String description(Map<?, ?> schema) {
        return schema.get("description") instanceof String text ? text
                : schema.get("title") instanceof String title ? title : "";
    }

    /**
     * Follows local references and unwraps an {@code anyOf} or {@code oneOf} that only adds {@code null}. A reference
     * that is already being expanded becomes an object without properties.
     */
    private static Map<?, ?> resolve(Map<?, ?> schema, Expansion expansion) {
        Map<?, ?> current = schema;
        // Bounded, so that references that point at each other cannot loop forever
        for (int i = 0; i < MAX_DEPTH; i++) {
            Map<?, ?> next;
            if (current.get("$ref") instanceof String ref) {
                if (!expansion.references.add(ref)) {
                    return Map.of("type", "object");
                }
                next = Objects.requireNonNullElse(lookup(ref, expansion.root), Map.of());
            } else {
                next = nonNullBranch(current);
                if (next == null) {
                    return current;
                }
            }
            current = next;
        }
        return current;
    }

    private static @Nullable Map<?, ?> lookup(String ref, Map<?, ?> root) {
        if (!ref.startsWith("#/")) {
            return null;
        }
        Object node = root;
        for (String part : ref.substring(2).split("/")) {
            if (!(node instanceof Map<?, ?> map)) {
                return null;
            }
            node = map.get(part.replace("~1", "/").replace("~0", "~"));
        }
        return node instanceof Map<?, ?> map ? map : null;
    }

    private static @Nullable Map<?, ?> nonNullBranch(Map<?, ?> schema) {
        Object branches = schema.containsKey("anyOf") ? schema.get("anyOf") : schema.get("oneOf");
        if (!(branches instanceof List<?> list)) {
            return null;
        }
        List<Map<?, ?>> nonNull = new ArrayList<>();
        for (Object branch : list) {
            if (branch instanceof Map<?, ?> map && !"null".equals(map.get("type"))) {
                nonNull.add(map);
            }
        }
        return nonNull.size() == 1 ? nonNull.get(0) : null;
    }

    private static String schemaType(Map<?, ?> schema) {
        Object type = schema.get("type");
        if (type instanceof List<?> types) {
            type = types.stream().filter(t -> t != null && !"null".equals(t)).findFirst().orElse(null);
        }
        if (type instanceof String text) {
            return text;
        }
        return schema.containsKey("properties") || schema.containsKey("additionalProperties") ? "object" : "string";
    }

    private static Map<String, Object> freeFormObjectSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("additionalProperties", true);
        return schema;
    }

    private static Map<String, Object> objectSchema(List<ToolInput> fields, @Nullable String description) {
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        for (ToolInput field : fields) {
            properties.put(field.name(), toJsonSchema(field));
            if (field.required()) {
                required.add(field.name());
            }
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        if (description != null && !description.isBlank()) {
            schema.put("description", description);
        }
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    private static String jsonType(ToolInputType type) {
        return switch (type) {
            case BOOLEAN -> "boolean";
            case NUMBER -> "number";
            case INTEGER -> "integer";
            case LIST -> "array";
            case OBJECT -> "object";
            case STRING -> "string";
        };
    }

    /**
     * The state of converting one schema.
     */
    private static class Expansion {
        final Map<?, ?> root;
        // The references that lead to the current position
        final Set<String> references = new HashSet<>();
        int remaining = MAX_INPUTS;
        int remainingOptions = MAX_OPTIONS;

        Expansion(Map<?, ?> root) {
            this.root = root;
            references.add("#");
        }
    }
}
