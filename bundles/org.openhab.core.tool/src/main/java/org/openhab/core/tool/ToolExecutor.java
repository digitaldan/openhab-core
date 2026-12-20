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

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The {@link ToolExecutor} is used to call {@link Tool}s, e.g. by the tool loop, the sentence matcher, the MCP add-on
 * and rules.
 * <p>
 * A call:
 * <ol>
 * <li>looks up the tool in the {@link ToolRegistry};</li>
 * <li>checks {@link ToolPermissions}, and returns {@link Outcome.Status#NOT_FOUND} if the caller may not use the
 * tool;</li>
 * <li>validates the inputs against {@link Tool#getInputs}, converting values to the types defined by
 * {@link ToolInputType}, e.g. the string {@code "21.5"} to a number for a {@link ToolInputType#NUMBER} input;</li>
 * <li>returns {@link Outcome.Status#NEEDS_CONFIRMATION} if the call must be confirmed and {@code confirmed} is
 * {@code false};</li>
 * <li>calls the tool on a shared thread pool, and interrupts it after {@link Tool#getTimeout}, or 30 seconds if the
 * tool has no timeout of its own.</li>
 * </ol>
 * Errors are not thrown but returned as an {@link Outcome}.
 *
 * @author Dan Cunningham - Initial contribution
 * @since 5.3.0
 */
@NonNullByDefault
public interface ToolExecutor {

    /**
     * Calls a tool.
     *
     * @param toolUid the UID of the tool
     * @param inputs the input values, keyed by input name
     * @param context the caller and details of the request
     * @param confirmed whether the user has already confirmed the call
     * @return the outcome of the call
     */
    Outcome call(String toolUid, Map<String, @Nullable Object> inputs, ToolContext context, boolean confirmed);

    /**
     * The outcome of a tool call.
     *
     * @param status the status of the call
     * @param text the result for {@link Status#DONE}, the localized label of the tool for
     *            {@link Status#NEEDS_CONFIRMATION}, otherwise the reason
     */
    record Outcome(Status status, String text) {

        public enum Status {
            /** The tool was called successfully. */
            DONE,
            /** The inputs were invalid and the tool was not called. The caller may retry with other inputs. */
            INVALID_INPUT,
            /** The tool failed. The caller may retry. */
            FAILED,
            /**
             * The tool did not finish in time and was interrupted. It may still have had an effect, so the caller
             * should not retry.
             */
            TIMED_OUT,
            /** The tool failed and the conversation should end. */
            STOPPED,
            /** The tool did not handle the request. */
            DECLINED,
            /**
             * The call must be confirmed by the user, then made again with {@code confirmed} set to {@code true}. The
             * caller asks the question, e.g. using the label of the tool and the inputs.
             */
            NEEDS_CONFIRMATION,
            /** No tool exists with the given UID, or the caller may not use it. */
            NOT_FOUND
        }
    }
}
