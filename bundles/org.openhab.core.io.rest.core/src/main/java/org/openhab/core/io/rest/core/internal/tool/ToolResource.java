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
package org.openhab.core.io.rest.core.internal.tool;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.auth.Role;
import org.openhab.core.io.rest.JSONResponse;
import org.openhab.core.io.rest.LocaleService;
import org.openhab.core.io.rest.RESTConstants;
import org.openhab.core.io.rest.RESTResource;
import org.openhab.core.io.rest.Stream2JSONInputStream;
import org.openhab.core.io.rest.core.internal.tool.ToolGroupDTO.ToolDTO;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolAccess;
import org.openhab.core.tool.ToolGroup;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolRegistry;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jakartars.whiteboard.JakartarsWhiteboardConstants;
import org.osgi.service.jakartars.whiteboard.propertytypes.JSONRequired;
import org.osgi.service.jakartars.whiteboard.propertytypes.JakartarsApplicationSelect;
import org.osgi.service.jakartars.whiteboard.propertytypes.JakartarsName;
import org.osgi.service.jakartars.whiteboard.propertytypes.JakartarsResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

/**
 * This class acts as a REST resource for the groups of the tools of assistants, and lets administrators choose who may
 * use them.
 *
 * @author Dan Cunningham - Initial contribution
 */
@Component
@JakartarsResource
@JakartarsName(ToolResource.PATH_TOOLS)
@JakartarsApplicationSelect("(" + JakartarsWhiteboardConstants.JAKARTA_RS_NAME + "=" + RESTConstants.JAX_RS_NAME + ")")
@JSONRequired
@Path(ToolResource.PATH_TOOLS)
@RolesAllowed({ Role.ADMIN })
@SecurityRequirement(name = "oauth2", scopes = { "admin" })
@Tag(name = ToolResource.PATH_TOOLS)
@NonNullByDefault
public class ToolResource implements RESTResource {

    /** The URI path to this resource */
    public static final String PATH_TOOLS = "tools";

    // The groups of openHAB itself have no section.
    private static final Comparator<ToolGroupDTO> BY_SECTION_AND_LABEL = Comparator
            .comparing(ToolGroupDTO::section, Comparator.nullsFirst(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(ToolGroupDTO::label, String.CASE_INSENSITIVE_ORDER).thenComparing(ToolGroupDTO::uid);

    private final Logger logger = LoggerFactory.getLogger(ToolResource.class);
    private final LocaleService localeService;
    private final ToolGroupRegistry toolGroupRegistry;
    private final ToolRegistry toolRegistry;

    @Activate
    public ToolResource(final @Reference LocaleService localeService,
            final @Reference ToolGroupRegistry toolGroupRegistry, final @Reference ToolRegistry toolRegistry) {
        this.localeService = localeService;
        this.toolGroupRegistry = toolGroupRegistry;
        this.toolRegistry = toolRegistry;
    }

    @GET
    @Path("/groups")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getToolGroups", summary = "Get all groups of tools, with their tools and who may use them.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = ToolGroupDTO.class)))) })
    public Response getToolGroups(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language) {
        Locale locale = localeService.getLocale(language);
        Map<String, ToolGroup> groups = new HashMap<>();
        toolGroupRegistry.getAll().forEach(group -> groups.put(group.getUID(), group));
        Map<String, List<ToolDTO>> tools = new HashMap<>();
        for (Tool tool : toolRegistry.getAll()) {
            ToolGroup group = getGroup(tool);
            if (group == null) {
                continue;
            }
            // The group of the tools of a bundle that do not name one is not in the registry.
            groups.putIfAbsent(group.getUID(), group);
            ToolDTO dto = map(tool, group, locale);
            if (dto != null) {
                Objects.requireNonNull(tools.computeIfAbsent(group.getUID(), uid -> new ArrayList<>())).add(dto);
            }
        }
        List<ToolGroupDTO> dtos = new ArrayList<>();
        groups.forEach((uid, group) -> {
            ToolGroupDTO dto = map(group, tools.getOrDefault(uid, List.of()), locale);
            if (dto != null) {
                dtos.add(dto);
            }
        });
        return Response.ok(new Stream2JSONInputStream(dtos.stream().sorted(BY_SECTION_AND_LABEL))).build();
    }

    @PUT
    @Path("/groups/{uid}/access")
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "setToolGroupAccess", summary = "Sets who may use a group of tools.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "400", description = "The access is unknown or not possible for the group."),
            @ApiResponse(responseCode = "404", description = "Tool group not found.") })
    public Response setToolGroupAccess(@PathParam("uid") @Parameter(description = "tool group UID") String uid,
            @Parameter(description = "who may use the group", required = true, schema = @Schema(implementation = ToolAccess.class)) @Nullable String access) {
        ToolGroup group = findGroup(uid);
        if (group == null) {
            return groupNotFound(uid);
        }
        try {
            toolGroupRegistry.setAccess(group, parse(access));
        } catch (IllegalArgumentException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST,
                    "The access of tool group " + uid + " cannot be '" + access + "'!");
        }
        return Response.ok().build();
    }

    @DELETE
    @Path("/groups/{uid}/access")
    @Operation(operationId = "resetToolGroupAccess", summary = "Goes back to the default of who may use a group of tools.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "404", description = "Tool group not found.") })
    public Response resetToolGroupAccess(@PathParam("uid") @Parameter(description = "tool group UID") String uid) {
        ToolGroup group = findGroup(uid);
        if (group == null) {
            return groupNotFound(uid);
        }
        toolGroupRegistry.setAccess(group, null);
        return Response.ok().build();
    }

    @PUT
    @Path("/{uid}/access")
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "setToolAccess", summary = "Sets who may use a tool, instead of those who may use its group.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "400", description = "The access is unknown or cannot be set for the tool."),
            @ApiResponse(responseCode = "404", description = "Tool not found.") })
    public Response setToolAccess(@PathParam("uid") @Parameter(description = "tool UID") String uid,
            @Parameter(description = "who may use the tool", required = true, schema = @Schema(implementation = ToolAccess.class)) @Nullable String access) {
        Tool tool = toolRegistry.get(uid);
        if (tool == null) {
            return toolNotFound(uid);
        }
        try {
            toolGroupRegistry.setToolAccess(tool, parse(access));
        } catch (IllegalArgumentException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST,
                    "The access of tool " + uid + " cannot be set to '" + access + "'!");
        }
        return Response.ok().build();
    }

    @DELETE
    @Path("/{uid}/access")
    @Operation(operationId = "resetToolAccess", summary = "Lets those use a tool who may use its group.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "400", description = "The access cannot be set for the tool."),
            @ApiResponse(responseCode = "404", description = "Tool not found.") })
    public Response resetToolAccess(@PathParam("uid") @Parameter(description = "tool UID") String uid) {
        Tool tool = toolRegistry.get(uid);
        if (tool == null) {
            return toolNotFound(uid);
        }
        try {
            toolGroupRegistry.setToolAccess(tool, null);
        } catch (IllegalArgumentException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST,
                    "The access of tool " + uid + " cannot be set!");
        }
        return Response.ok().build();
    }

    private static ToolAccess parse(@Nullable String access) {
        return ToolAccess.valueOf(Objects.requireNonNullElse(access, "").trim());
    }

    private @Nullable ToolGroup findGroup(String uid) {
        ToolGroup registered = toolGroupRegistry.get(uid);
        if (registered != null) {
            return registered;
        }
        for (Tool tool : toolRegistry.getAll()) {
            ToolGroup group = getGroup(tool);
            if (group != null && group.getUID().equals(uid)) {
                return group;
            }
        }
        return null;
    }

    private @Nullable ToolGroup getGroup(Tool tool) {
        try {
            return toolGroupRegistry.getGroup(tool);
        } catch (RuntimeException e) {
            logger.warn("Leaving out tool '{}' because it failed", tool.getUID(), e);
            return null;
        }
    }

    private @Nullable ToolDTO map(Tool tool, ToolGroup group, Locale locale) {
        try {
            return new ToolDTO(tool.getUID(), Objects.requireNonNull(tool.getLabel(locale)), tool.getEffect(),
                    toolGroupRegistry.getToolAccess(tool), hasToolAccess(group) && tool.getAccessName() != null);
        } catch (RuntimeException e) {
            logger.warn("Leaving out tool '{}' because it failed", tool.getUID(), e);
            return null;
        }
    }

    private @Nullable ToolGroupDTO map(ToolGroup group, List<ToolDTO> tools, Locale locale) {
        try {
            return new ToolGroupDTO(group.getUID(), Objects.requireNonNull(group.getLabel(locale)),
                    group.getDescription(locale), group.getSection(locale), toolGroupRegistry.getAccess(group),
                    group.getDefaultAccess(), group.isAdministratorsOnly(), hasToolAccess(group),
                    tools.stream().sorted(Comparator.comparing(ToolDTO::label, String.CASE_INSENSITIVE_ORDER)
                            .thenComparing(ToolDTO::uid)).toList());
        } catch (RuntimeException e) {
            logger.warn("Leaving out tool group '{}' because it failed", group.getUID(), e);
            return null;
        }
    }

    /**
     * Returns whether the access of a tool counts. It does not in a group for administrators only.
     */
    private static boolean hasToolAccess(ToolGroup group) {
        return group.hasToolAccess() && !group.isAdministratorsOnly();
    }

    private static Response toolNotFound(String uid) {
        return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Tool " + uid + " does not exist!");
    }

    private static Response groupNotFound(String uid) {
        return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Tool group " + uid + " does not exist!");
    }
}
