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
package org.openhab.core.tool.internal;

import java.io.Serial;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.common.ThreadPoolManager;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolDeclinedException;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolPermissions;
import org.openhab.core.tool.ToolRegistry;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link ToolExecutorImpl} is the implementation of the {@link ToolExecutor}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ToolExecutor.class)
public class ToolExecutorImpl implements ToolExecutor {

    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    private final Logger logger = LoggerFactory.getLogger(ToolExecutorImpl.class);
    private final ExecutorService executor = ThreadPoolManager.getPool("tool");
    private final ToolRegistry registry;
    private final ToolPermissions permissions;
    private final Duration timeout;

    @Activate
    public ToolExecutorImpl(final @Reference ToolRegistry registry, final @Reference ToolPermissions permissions) {
        this(registry, permissions, DEFAULT_TIMEOUT);
    }

    ToolExecutorImpl(ToolRegistry registry, ToolPermissions permissions, Duration timeout) {
        this.registry = registry;
        this.permissions = permissions;
        this.timeout = timeout;
    }

    @Override
    public Outcome call(String toolUid, Map<String, @Nullable Object> inputs, ToolContext context, boolean confirmed) {
        Tool tool = registry.get(toolUid);
        if (tool == null) {
            return notFound(toolUid);
        }

        Locale locale = context.locale();
        Map<String, Object> values;
        Duration callTimeout;
        try {
            ToolPermissions.Decision decision = permissions.check(tool, context.caller());
            if (decision == ToolPermissions.Decision.DENY) {
                // Same answer as for a missing tool, so callers cannot find out which tools they are not allowed to use
                return notFound(toolUid);
            }
            try {
                values = convertFields(tool.getInputs(locale), inputs, "");
            } catch (InvalidInputException e) {
                return new Outcome(Outcome.Status.INVALID_INPUT, message(e));
            }
            if (decision == ToolPermissions.Decision.CONFIRM && !confirmed) {
                return new Outcome(Outcome.Status.NEEDS_CONFIRMATION, tool.getLabel(locale));
            }
            callTimeout = Objects.requireNonNullElse(tool.getTimeout(), timeout);
        } catch (RuntimeException e) {
            logger.warn("Tool '{}' could not be called", toolUid, e);
            return new Outcome(Outcome.Status.FAILED, "The tool '" + toolUid + "' failed.");
        }

        logger.debug("Calling tool '{}' for {} with inputs {}", toolUid, context.caller(), values.keySet());
        CountDownLatch started = new CountDownLatch(1);
        Future<String> future = executor.submit(() -> {
            started.countDown();
            return tool.call(values, context);
        });
        try {
            // The timeout starts when the call starts, not while it waits for a free thread
            if (!started.await(timeout.toMillis(), TimeUnit.MILLISECONDS) && future.cancel(false)) {
                return new Outcome(Outcome.Status.FAILED,
                        "The tool '" + toolUid + "' could not be started because too many tools are running.");
            }
            return new Outcome(Outcome.Status.DONE, future.get(callTimeout.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            future.cancel(true);
            return new Outcome(Outcome.Status.TIMED_OUT, "The tool '" + toolUid
                    + "' did not finish in time. It may still have done what was asked, so do not call it again.");
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return new Outcome(Outcome.Status.FAILED, "The call to '" + toolUid + "' was interrupted.");
        } catch (ExecutionException e) {
            return failure(toolUid, e.getCause());
        }
    }

    private static Outcome notFound(String toolUid) {
        return new Outcome(Outcome.Status.NOT_FOUND, "There is no tool '" + toolUid + "'.");
    }

    private Outcome failure(String toolUid, @Nullable Throwable cause) {
        if (cause instanceof ToolDeclinedException declined) {
            return new Outcome(Outcome.Status.DECLINED, message(declined));
        }
        if (cause instanceof ToolException toolException) {
            return new Outcome(toolException.isUnrecoverable() ? Outcome.Status.STOPPED : Outcome.Status.FAILED,
                    message(toolException));
        }
        logger.warn("Tool '{}' failed unexpectedly", toolUid, cause);
        return new Outcome(Outcome.Status.FAILED, "The tool '" + toolUid + "' failed.");
    }

    private static String message(Exception e) {
        String message = e.getMessage();
        return message != null ? message : e.getClass().getSimpleName();
    }

    private Map<String, Object> convertFields(List<ToolInput> fields, Map<?, ?> values, String path)
            throws InvalidInputException {
        for (Object key : values.keySet()) {
            String name = String.valueOf(key);
            if (fields.stream().noneMatch(field -> field.name().equals(name))) {
                throw new InvalidInputException("Unknown input '" + path + name + "'.");
            }
        }
        Map<String, Object> converted = new LinkedHashMap<>();
        for (ToolInput field : fields) {
            Object value = values.get(field.name());
            if (value == null) {
                if (field.required()) {
                    throw new InvalidInputException("Missing required input '" + path + field.name() + "'.");
                }
            } else {
                converted.put(field.name(), convert(field, value, path + field.name()));
            }
        }
        return Collections.unmodifiableMap(converted);
    }

    private Object convert(ToolInput input, Object value, String path) throws InvalidInputException {
        return switch (input.type()) {
            case BOOLEAN -> {
                if (value instanceof Boolean bool) {
                    yield bool;
                }
                if (value instanceof String text && ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text))) {
                    yield Boolean.parseBoolean(text);
                }
                throw new InvalidInputException("Input '" + path + "' must be true or false.");
            }
            case STRING -> {
                if (value instanceof Map || value instanceof List) {
                    throw new InvalidInputException("Input '" + path + "' must be text.");
                }
                String text = String.valueOf(value);
                if (input.options().isEmpty()) {
                    yield text;
                }
                yield input.options().stream().filter(option -> option.equalsIgnoreCase(text)).findFirst()
                        .orElseThrow(() -> new InvalidInputException(
                                "Input '" + path + "' must be one of: " + String.join(", ", input.options()) + "."));
            }
            case NUMBER -> toBigDecimal(value, path);
            case INTEGER -> {
                try {
                    yield toBigDecimal(value, path).longValueExact();
                } catch (ArithmeticException e) {
                    throw new InvalidInputException("Input '" + path + "' must be a whole number.");
                }
            }
            case LIST -> {
                ToolInput items = input.items();
                if (!(value instanceof List<?> list) || items == null) {
                    throw new InvalidInputException("Input '" + path + "' must be a list.");
                }
                List<Object> converted = new ArrayList<>();
                for (int i = 0; i < list.size(); i++) {
                    Object item = list.get(i);
                    if (item == null) {
                        throw new InvalidInputException("Input '" + path + "[" + i + "]' must not be empty.");
                    }
                    converted.add(convert(items, item, path + "[" + i + "]"));
                }
                yield Collections.unmodifiableList(converted);
            }
            case OBJECT -> {
                if (!(value instanceof Map<?, ?> map)) {
                    throw new InvalidInputException("Input '" + path + "' must be an object.");
                }
                yield input.fields().isEmpty() ? anyFields(map) : convertFields(input.fields(), map, path + ".");
            }
        };
    }

    private static Map<String, Object> anyFields(Map<?, ?> map) {
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, value) -> {
            if (value != null) {
                copy.put(String.valueOf(key), value);
            }
        });
        return Collections.unmodifiableMap(copy);
    }

    private static BigDecimal toBigDecimal(Object value, String path) throws InvalidInputException {
        if (value instanceof BigDecimal number) {
            return number;
        }
        if (value instanceof Number || value instanceof String) {
            try {
                return new BigDecimal(value.toString().trim());
            } catch (NumberFormatException e) {
                throw new InvalidInputException("Input '" + path + "' must be a number.");
            }
        }
        throw new InvalidInputException("Input '" + path + "' must be a number.");
    }

    private static class InvalidInputException extends Exception {

        @Serial
        private static final long serialVersionUID = 1L;

        InvalidInputException(String message) {
            super(message);
        }
    }
}
