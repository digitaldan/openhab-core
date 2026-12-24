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
package org.openhab.core.automation;

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The result of running a {@link Rule} with {@link RuleManager#runAsyncWithResult}.
 *
 * @param outcome how the run ended
 * @param context a copy of the rule context after the run, including possible return values
 * @param error the first error of the run, or {@code null} if there was none
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.4.0
 */
@NonNullByDefault
public record RuleRunResult(Outcome outcome, Map<String, @Nullable Object> context, @Nullable Throwable error) {

    public enum Outcome {
        /** The actions ran without errors. */
        COMPLETED,
        /** A condition was not met. No action ran. */
        CONDITIONS_NOT_MET,
        /**
         * A condition or an action threw an error. Actions after a failed action still ran, unless the rule was
         * stopped.
         */
        FAILED,
        /**
         * The rule was stopped during the run, e.g. because it was disabled, updated or removed, so some or all of its
         * actions did not run. The actions that ran did not fail.
         */
        STOPPED,
        /** The rule did not run. It does not exist, is disabled or was not idle, or the rule engine has not started. */
        NOT_RUN
    }
}
