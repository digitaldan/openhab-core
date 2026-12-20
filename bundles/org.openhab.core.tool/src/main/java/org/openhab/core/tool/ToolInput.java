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

import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The {@link ToolInput} record describes an input of a {@link Tool}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 *
 * @param name the name of the input
 * @param type the type of the input
 * @param description the description of the input, for models and UIs
 * @param options if not empty, the allowed values of a {@link ToolInputType#STRING} input
 * @param required whether the input is required
 * @param fields the fields of an {@link ToolInputType#OBJECT} input, empty for other types; an object input without
 *            fields accepts any keys and its values are passed on unchanged
 * @param items the type of the elements of a {@link ToolInputType#LIST} input, {@code null} for other types; its name
 *            is ignored
 */
@NonNullByDefault
public record ToolInput(String name, ToolInputType type, String description, List<String> options, boolean required,
        List<ToolInput> fields, @Nullable ToolInput items) {

    public ToolInput {
        options = List.copyOf(options);
        fields = List.copyOf(fields);
        if (type == ToolInputType.LIST && items == null) {
            throw new IllegalArgumentException("A list input needs items: " + name);
        }
        if (type != ToolInputType.LIST && items != null) {
            throw new IllegalArgumentException("Only a list input has items: " + name);
        }
        if (type != ToolInputType.OBJECT && !fields.isEmpty()) {
            throw new IllegalArgumentException("Only an object input has fields: " + name);
        }
        if (type != ToolInputType.STRING && !options.isEmpty()) {
            throw new IllegalArgumentException("Only a text input has options: " + name);
        }
    }

    /**
     * Creates a {@link ToolInputType#BOOLEAN}, {@link ToolInputType#STRING}, {@link ToolInputType#NUMBER} or
     * {@link ToolInputType#INTEGER} input.
     */
    public ToolInput(String name, ToolInputType type, String description, boolean required) {
        this(name, type, description, List.of(), required, List.of(), null);
    }

    /**
     * Creates a {@link ToolInputType#STRING} input that only allows the given values.
     */
    public static ToolInput choice(String name, String description, List<String> options, boolean required) {
        return new ToolInput(name, ToolInputType.STRING, description, options, required, List.of(), null);
    }

    /**
     * Creates a {@link ToolInputType#LIST} input.
     *
     * @param items the type of the list elements
     */
    public static ToolInput list(String name, String description, ToolInput items, boolean required) {
        return new ToolInput(name, ToolInputType.LIST, description, List.of(), required, List.of(), items);
    }

    /**
     * Creates an {@link ToolInputType#OBJECT} input.
     *
     * @param fields the fields of the object
     */
    public static ToolInput object(String name, String description, List<ToolInput> fields, boolean required) {
        return new ToolInput(name, ToolInputType.OBJECT, description, List.of(), required, fields, null);
    }
}
