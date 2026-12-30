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
package org.openhab.core.io.rest.voice.internal;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.audio.AudioManager;
import org.openhab.core.audio.AudioSink;
import org.openhab.core.audio.AudioSource;
import org.openhab.core.auth.Role;
import org.openhab.core.auth.UserRegistry;
import org.openhab.core.io.rest.JSONResponse;
import org.openhab.core.io.rest.LocaleService;
import org.openhab.core.io.rest.RESTConstants;
import org.openhab.core.io.rest.RESTResource;
import org.openhab.core.library.types.PercentType;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.VoiceManager;
import org.openhab.core.voice.dialog.DialogContext;
import org.openhab.core.voice.dialog.trigger.ks.KSService;
import org.openhab.core.voice.security.AudioSourceUsers;
import org.openhab.core.voice.stt.STTService;
import org.openhab.core.voice.text.HumanLanguageInterpreter;
import org.openhab.core.voice.text.InterpretationArguments;
import org.openhab.core.voice.text.InterpretationException;
import org.openhab.core.voice.text.conversation.Conversation;
import org.openhab.core.voice.text.conversation.ConversationManager;
import org.openhab.core.voice.tts.TTSService;
import org.openhab.core.voice.tts.Voice;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jakartars.whiteboard.JakartarsWhiteboardConstants;
import org.osgi.service.jakartars.whiteboard.propertytypes.JSONRequired;
import org.osgi.service.jakartars.whiteboard.propertytypes.JakartarsApplicationSelect;
import org.osgi.service.jakartars.whiteboard.propertytypes.JakartarsName;
import org.osgi.service.jakartars.whiteboard.propertytypes.JakartarsResource;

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
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.SecurityContext;

/**
 * This class acts as a REST resource for voice features.
 *
 * @author Kai Kreuzer - Initial contribution
 * @author Laurent Garnier - add TTS feature to the REST API
 * @author Markus Rathgeb - Migrated to JAX-RS Whiteboard Specification
 * @author Wouter Born - Migrated to OpenAPI annotations
 */
@Component
@JakartarsResource
@JakartarsName(VoiceResource.PATH_VOICE)
@JakartarsApplicationSelect("(" + JakartarsWhiteboardConstants.JAKARTA_RS_NAME + "=" + RESTConstants.JAX_RS_NAME + ")")
@JSONRequired
@Path(VoiceResource.PATH_VOICE)
@RolesAllowed({ Role.USER, Role.ADMIN })
@Tag(name = VoiceResource.PATH_VOICE)
@NonNullByDefault
public class VoiceResource implements RESTResource {

    /** The URI path to this resource */
    public static final String PATH_VOICE = "voice";

    private final LocaleService localeService;
    private final AudioManager audioManager;
    private final VoiceManager voiceManager;
    private final ConversationManager conversationManager;
    private final ToolRegistry toolRegistry;
    private final AudioSourceUsers audioSourceUsers;
    private final UserRegistry userRegistry;

    @Activate
    public VoiceResource( //
            final @Reference LocaleService localeService, //
            final @Reference AudioManager audioManager, //
            final @Reference VoiceManager voiceManager, //
            final @Reference ConversationManager conversationManager, //
            final @Reference ToolRegistry toolRegistry, //
            final @Reference AudioSourceUsers audioSourceUsers, //
            final @Reference UserRegistry userRegistry) {
        this.localeService = localeService;
        this.audioManager = audioManager;
        this.voiceManager = voiceManager;
        this.conversationManager = conversationManager;
        this.toolRegistry = toolRegistry;
        this.audioSourceUsers = audioSourceUsers;
        this.userRegistry = userRegistry;
    }

    @GET
    @Path("/audiosources/users")
    @RolesAllowed({ Role.ADMIN })
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getAudioSourceUsers", summary = "Get the users assigned to audio sources and the users that can be assigned. Audio sources that use the login of their device are left out.", security = {
            @SecurityRequirement(name = "oauth2", scopes = { "admin" }) }, responses = {
                    @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = AudioSourceUsersDTO.class))) })
    public Response getAudioSourceUsers(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language) {
        Locale locale = localeService.getLocale(language);
        Map<String, String> assigned = new TreeMap<>(audioSourceUsers.getAssignedUsers());
        AudioSourceUsersDTO dto = new AudioSourceUsersDTO();
        dto.sources = new ArrayList<>();
        for (AudioSource source : audioManager.getAllSources()) {
            String username = assigned.remove(source.getId());
            if (source.getAuthentication() == null) {
                dto.sources.add(sourceDTO(source.getId(), source.getLabel(locale), username, true));
            }
        }
        assigned.forEach((id, username) -> dto.sources.add(sourceDTO(id, null, username, false)));
        dto.users = userRegistry.getAll().stream().map(user -> {
            AudioSourceUsersDTO.UserDTO userDTO = new AudioSourceUsersDTO.UserDTO();
            userDTO.name = user.getName();
            Set<String> roles = user.getRoles();
            // missing in a users file edited by hand
            userDTO.admin = roles != null && roles.contains(Role.ADMIN);
            return userDTO;
        }).sorted(Comparator.comparing(user -> user.name)).toList();
        return Response.ok(dto).build();
    }

    private static AudioSourceUsersDTO.SourceDTO sourceDTO(String id, @Nullable String label, @Nullable String username,
            boolean available) {
        AudioSourceUsersDTO.SourceDTO dto = new AudioSourceUsersDTO.SourceDTO();
        dto.id = id;
        dto.label = label != null ? label : id;
        dto.user = username;
        dto.available = available;
        return dto;
    }

    @PUT
    @Path("/audiosources/{id}/user")
    @RolesAllowed({ Role.ADMIN })
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "setAudioSourceUser", summary = "Assign a user to an audio source. What is said to it is then done as this user.", security = {
            @SecurityRequirement(name = "oauth2", scopes = { "admin" }) }, responses = {
                    @ApiResponse(responseCode = "200", description = "OK"),
                    @ApiResponse(responseCode = "400", description = "The user does not exist, or the audio source uses the login of its device") })
    public Response setAudioSourceUser(@PathParam("id") @Parameter(description = "audio source ID") String id,
            @Parameter(description = "username", required = true) String username) {
        try {
            audioSourceUsers.assignUser(id, username.trim());
            return Response.ok(null, MediaType.TEXT_PLAIN).build();
        } catch (IllegalArgumentException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    @DELETE
    @Path("/audiosources/{id}/user")
    @RolesAllowed({ Role.ADMIN })
    @Operation(operationId = "removeAudioSourceUser", summary = "Remove the user assigned to an audio source.", security = {
            @SecurityRequirement(name = "oauth2", scopes = { "admin" }) }, responses = {
                    @ApiResponse(responseCode = "200", description = "OK") })
    public Response removeAudioSourceUser(@PathParam("id") @Parameter(description = "audio source ID") String id) {
        audioSourceUsers.removeUser(id);
        return Response.ok(null, MediaType.TEXT_PLAIN).build();
    }

    @GET
    @Path("/conversations")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "listConversations", summary = "Get the metadata of all conversations.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = ConversationInfoDTO.class)))) })
    public Response listConversations() {
        List<ConversationInfoDTO> dtos = conversationManager.getConversations().stream()
                .sorted(java.util.Comparator.comparing(Conversation::getId)).map(ConversationMapper::mapInfo).toList();
        return Response.ok(dtos).build();
    }

    @GET
    @Path("/conversations/{id: " + ConversationManager.CONVERSATION_ID_REGEX + "}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getConversationById", summary = "Get a conversation.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = ConversationDTO.class))),
            @ApiResponse(responseCode = "404", description = "Conversation not found") })
    public Response getConversation(@PathParam("id") @Parameter(description = "conversation id") String id) {
        Conversation conversation = conversationManager.getConversation(id, false);
        if (conversation == null) {
            return JSONResponse.createErrorResponse(Status.NOT_FOUND, "No conversation found");
        }
        return Response.ok(ConversationMapper.map(conversation)).build();
    }

    @DELETE
    @Path("/conversations/{id: " + ConversationManager.CONVERSATION_ID_REGEX + "}")
    @Operation(operationId = "deleteConversationById", summary = "Deletes a full conversation or its messages since a given message id.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "404", description = "Conversation or message not found") })
    public Response deleteConversation(@PathParam("id") @Parameter(description = "conversation id") String id,
            @QueryParam("messageId") @Parameter(description = "Optional message ID") @Nullable Integer messageID) {
        Conversation conversation = conversationManager.getConversation(id, false);
        if (conversation == null) {
            return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Conversation not found");
        }
        if (messageID != null) {
            if (!conversation.removeSinceMessage(messageID)) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Message not found");
            }
        } else {
            conversationManager.removeConversation(id);
        }
        return Response.ok().build();
    }

    @GET
    @Path("/interpreters")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getVoiceInterpreters", summary = "Get the list of all interpreters.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = HumanLanguageInterpreterDTO.class)))) })
    public Response getInterpreters(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language) {
        final Locale locale = localeService.getLocale(language);
        List<HumanLanguageInterpreterDTO> dtos = voiceManager.getHLIs().stream().map(hli -> HLIMapper.map(hli, locale))
                .toList();
        return Response.ok(dtos).build();
    }

    @GET
    @Path("/interpreters/{id: [a-zA-Z_0-9]+}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getVoiceInterpreterByUID", summary = "Gets a single interpreter.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = HumanLanguageInterpreterDTO.class)))),
            @ApiResponse(responseCode = "404", description = "Interpreter not found") })
    public Response getInterpreter(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @PathParam("id") @Parameter(description = "interpreter id") String id) {
        final Locale locale = localeService.getLocale(language);
        HumanLanguageInterpreter hli = voiceManager.getHLI(id);
        if (hli == null) {
            return JSONResponse.createErrorResponse(Status.NOT_FOUND, "No interpreter found");
        }

        HumanLanguageInterpreterDTO dto = HLIMapper.map(hli, locale);
        return Response.ok(dto).build();
    }

    @POST
    @Path("/interpreters/{ids: [a-zA-Z_0-9]+((,|%2[cC])[a-zA-Z_0-9]+)*}")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.TEXT_PLAIN)
    @Operation(operationId = "interpretText", summary = "Sends a text to a given human language interpreter(s).", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = String.class))),
            @ApiResponse(responseCode = "404", description = "No human language interpreter was found."),
            @ApiResponse(responseCode = "400", description = "Invalid conversation id or interpretation exception occurs") })
    public Response interpret(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @QueryParam("conversation") @Parameter(description = "Conversation id, if not blank it must match "
                    + ConversationManager.CONVERSATION_ID_REGEX
                    + "; if absent or blank, the conversation is not persisted") @Nullable String conversationId,
            @DefaultValue("*") @QueryParam("llmTools") @Parameter(description = "Comma separated list of llm-tool ids; absent or * wildcard for all tools the user may use, empty for none") @Nullable List<String> llmToolIds,
            @QueryParam("locationItem") @Parameter(description = "Location item id to contextualize the command") @Nullable String locationItem,
            @Parameter(description = "text to interpret", required = true) String text,
            @PathParam("ids") @Parameter(description = "comma separated list of interpreter ids") String ids,
            @Context SecurityContext securityContext) {
        if (voiceManager.getHLIsByIds(ids).isEmpty()) {
            return JSONResponse.createErrorResponse(Status.NOT_FOUND, "No interpreter found");
        }

        final Locale locale = localeService.getLocale(language);
        InterpretationArguments args = new InterpretationArguments(ids, Objects.requireNonNullElse(conversationId, ""),
                llmToolIds == null ? "*" : String.join(",", llmToolIds), locationItem, locale, caller(securityContext));
        try {
            String answer = voiceManager.interpret(text, args);
            return Response.ok(answer, MediaType.TEXT_PLAIN).build();
        } catch (InterpretationException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    @POST
    @Path("/interpreters")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.TEXT_PLAIN)
    @Operation(operationId = "interpretTextByDefaultInterpreter", summary = "Sends a text to the default human language interpreter(s).", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = String.class))),
            @ApiResponse(responseCode = "404", description = "No human language interpreter was found."),
            @ApiResponse(responseCode = "400", description = "Invalid conversation id or interpretation exception occurs") })
    public Response interpret(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @QueryParam("conversation") @Parameter(description = "Conversation id, if not blank it must match "
                    + ConversationManager.CONVERSATION_ID_REGEX
                    + "; if absent or blank, the conversation is not persisted") @Nullable String conversationId,
            @DefaultValue("*") @QueryParam("llmTools") @Parameter(description = "Comma separated list of llm-tool ids; absent or * wildcard for all tools the user may use, empty for none") @Nullable List<String> llmToolIds,
            @QueryParam("locationItem") @Parameter(description = "Location item id to contextualize the command") @Nullable String locationItem,
            @Parameter(description = "text to interpret", required = true) String text,
            @Context SecurityContext securityContext) {
        final Locale locale = localeService.getLocale(language);
        if (voiceManager.getDefaultHLIs().isEmpty()) {
            return JSONResponse.createErrorResponse(Status.NOT_FOUND, "No interpreter found");
        }

        InterpretationArguments args = new InterpretationArguments("", Objects.requireNonNullElse(conversationId, ""),
                llmToolIds == null ? "*" : String.join(",", llmToolIds), locationItem, locale, caller(securityContext));
        try {
            String answer = voiceManager.interpret(text, args);
            return Response.ok(answer, MediaType.TEXT_PLAIN).build();
        } catch (InterpretationException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    @POST
    @Path("/interpret")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.TEXT_PLAIN)
    @Operation(operationId = "interpretJson", summary = "Sends a text to human language interpreter(s).", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = String.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request, invalid conversation id or interpretation exception occurs"),
            @ApiResponse(responseCode = "404", description = "No human language interpreter was found.") })
    public Response interpret(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @Parameter(description = "interpretation request", required = true) @Nullable InterpretationRequestDTO request,
            @Context SecurityContext securityContext) {
        String text = request != null ? request.text() : null;
        if (request == null || text == null || text.isBlank()) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, "Text must not be blank");
        }

        String hliIds;
        List<String> interpreters = request.interpreters() != null
                ? request.interpreters().stream().filter(Objects::nonNull).map(String::trim).toList()
                : null;
        if (interpreters == null || interpreters.isEmpty()) {
            if (voiceManager.getDefaultHLIs().isEmpty()) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "No interpreter found");
            }
            hliIds = "";
        } else {
            if (voiceManager.getHLIsByIds(interpreters).isEmpty()) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "No interpreter found");
            }
            hliIds = String.join(",", interpreters);
        }

        final Locale locale = localeService.getLocale(language);
        List<String> llmTools = request.llmTools() != null
                ? request.llmTools().stream().filter(Objects::nonNull).map(String::trim).toList()
                : null;
        InterpretationArguments args = new InterpretationArguments(hliIds,
                Objects.requireNonNullElse(request.conversationId(), ""),
                llmTools == null ? "*" : String.join(",", llmTools), request.locationItem(), locale,
                caller(securityContext));
        try {
            String answer = voiceManager.interpret(text, args);
            return Response.ok(answer, MediaType.TEXT_PLAIN).build();
        } catch (InterpretationException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    @GET
    @Path("/llmtools")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getLLMTools", summary = "Get the list of the LLM tools the user may use.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = LLMToolDTO.class)))) })
    public Response getLLMTools(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @Context SecurityContext securityContext) {
        final Locale locale = localeService.getLocale(language);
        List<LLMToolDTO> dtos = toolRegistry.getTools(caller(securityContext), Set.of()).stream()
                .map(tool -> LLMToolMapper.map(tool, locale)).toList();
        return Response.ok(dtos).build();
    }

    @GET
    @Path("/voices")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getVoices", summary = "Get the list of all voices.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = VoiceDTO.class)))) })
    public Response getVoices() {
        List<VoiceDTO> dtos = voiceManager.getAllVoices().stream().map(VoiceMapper::map).toList();
        return Response.ok(dtos).build();
    }

    @GET
    @Path("/defaultvoice")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "getDefaultVoice", summary = "Gets the default voice.", responses = {
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = VoiceDTO.class))),
            @ApiResponse(responseCode = "404", description = "No default voice was found.") })
    public Response getDefaultVoice() {
        Voice voice = voiceManager.getDefaultVoice();
        if (voice == null) {
            return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Default voice not found");
        }

        VoiceDTO dto = VoiceMapper.map(voice);
        return Response.ok(dto).build();
    }

    @POST
    @Path("/say")
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "textToSpeech", summary = "Speaks a given text with a given voice through the given audio sink.", responses = {
            @ApiResponse(responseCode = "200", description = "OK") })
    public Response say(@Parameter(description = "text to speak", required = true) String text,
            @QueryParam("voiceid") @Parameter(description = "voice id") @Nullable String voiceId,
            @QueryParam("sinkid") @Parameter(description = "audio sink id") @Nullable String sinkId,
            @QueryParam("volume") @Parameter(description = "volume level") @Nullable String volume) {
        PercentType volumePercent = null;
        if (volume != null && !volume.isBlank()) {
            volumePercent = new PercentType(volume);
        }
        voiceManager.say(text, voiceId, sinkId, volumePercent);
        return Response.ok(null, MediaType.TEXT_PLAIN).build();
    }

    @POST
    @Path("/dialog/start")
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "startDialog", summary = "Start dialog processing for a given audio source.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "404", description = "One of the given ids is wrong."),
            @ApiResponse(responseCode = "403", description = "What is said to the audio source is done as another user."),
            @ApiResponse(responseCode = "400", description = "Services are missing or language is not supported by services or dialog processing is already started for the audio source.") })
    public Response startDialog(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @QueryParam("sourceId") @Parameter(description = "source ID") @Nullable String sourceId,
            @QueryParam("ksId") @Parameter(description = "keywork spotter ID") @Nullable String ksId,
            @QueryParam("sttId") @Parameter(description = "Speech-to-Text ID") @Nullable String sttId,
            @QueryParam("ttsId") @Parameter(description = "Text-to-Speech ID") @Nullable String ttsId,
            @QueryParam("voiceId") @Parameter(description = "voice ID") @Nullable String voiceId,
            @QueryParam("hliIds") @Parameter(description = "comma separated list of interpreter IDs") @Nullable String hliIds,
            @QueryParam("sinkId") @Parameter(description = "audio sink ID") @Nullable String sinkId,
            @QueryParam("keyword") @Parameter(description = "keyword") @Nullable String keyword,
            @QueryParam("listeningItem") @Parameter(description = "listening item") @Nullable String listeningItem,
            @Context SecurityContext securityContext) {
        var dialogContextBuilder = voiceManager.getDialogContextBuilder();
        if (sourceId != null) {
            AudioSource source = audioManager.getSource(sourceId);
            if (source == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Audio source not found");
            }
            dialogContextBuilder.withSource(source);
        }
        if (ksId != null) {
            KSService ks = voiceManager.getKS(ksId);
            if (ks == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Keyword spotter not found");
            }
            dialogContextBuilder.withKS(ks);
        }
        if (sttId != null) {
            STTService stt = voiceManager.getSTT(sttId);
            if (stt == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Speech-to-Text not found");
            }
            dialogContextBuilder.withSTT(stt);
        }
        if (ttsId != null) {
            TTSService tts = voiceManager.getTTS(ttsId);
            if (tts == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Text-to-Speech not found");
            }
            dialogContextBuilder.withTTS(tts);
        }
        if (voiceId != null) {
            Voice voice = getVoice(voiceId);
            if (voice == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Voice not found");
            }
            dialogContextBuilder.withVoice(voice);
        }
        if (hliIds != null) {
            List<HumanLanguageInterpreter> interpreters = voiceManager.getHLIsByIds(hliIds);
            if (interpreters.isEmpty()) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Interpreter not found");
            }
            dialogContextBuilder.withHLIs(interpreters);
        }
        if (sinkId != null) {
            AudioSink sink = audioManager.getSink(sinkId);
            if (sink == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Audio sink not found");
            }
            dialogContextBuilder.withSink(sink);
        }
        if (listeningItem != null) {
            dialogContextBuilder.withListeningItem(listeningItem);
        }
        if (keyword != null) {
            dialogContextBuilder.withKeyword(keyword);
        }
        try {
            DialogContext dialogContext = dialogContextBuilder.withLocale(localeService.getLocale(language)).build();
            if (!mayListen(securityContext, dialogContext.source())) {
                return JSONResponse.createErrorResponse(Status.FORBIDDEN, "Access denied");
            }
            voiceManager.startDialog(dialogContext);
            return Response.ok(null, MediaType.TEXT_PLAIN).build();
        } catch (IllegalStateException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    @POST
    @Path("/dialog/stop")
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "stopDialog", summary = "Stop dialog processing for a given audio source.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "404", description = "No audio source was found."),
            @ApiResponse(responseCode = "400", description = "No dialog processing is started for the audio source.") })
    public Response stopDialog(
            @QueryParam("sourceId") @Parameter(description = "source ID") @Nullable String sourceId) {
        AudioSource source = null;
        if (sourceId != null) {
            source = audioManager.getSource(sourceId);
            if (source == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Audio source not found");
            }
        }
        try {
            voiceManager.stopDialog(source);
            return Response.ok(null, MediaType.TEXT_PLAIN).build();
        } catch (IllegalStateException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    @POST
    @Path("/listenandanswer")
    @Consumes(MediaType.TEXT_PLAIN)
    @Operation(operationId = "listenAndAnswer", summary = "Executes a simple dialog sequence without keyword spotting for a given audio source.", responses = {
            @ApiResponse(responseCode = "200", description = "OK"),
            @ApiResponse(responseCode = "404", description = "One of the given ids is wrong."),
            @ApiResponse(responseCode = "403", description = "What is said to the audio source is done as another user."),
            @ApiResponse(responseCode = "400", description = "Services are missing or language is not supported by services or dialog processing is already started for the audio source.") })
    public Response listenAndAnswer(
            @HeaderParam(HttpHeaders.ACCEPT_LANGUAGE) @Parameter(description = "language") @Nullable String language,
            @QueryParam("sourceId") @Parameter(description = "source ID") @Nullable String sourceId,
            @QueryParam("sttId") @Parameter(description = "Speech-to-Text ID") @Nullable String sttId,
            @QueryParam("ttsId") @Parameter(description = "Text-to-Speech ID") @Nullable String ttsId,
            @QueryParam("voiceId") @Parameter(description = "voice ID") @Nullable String voiceId,
            @QueryParam("hliIds") @Parameter(description = "interpreter IDs") @Nullable List<String> hliIds,
            @QueryParam("sinkId") @Parameter(description = "audio sink ID") @Nullable String sinkId,
            @QueryParam("listeningItem") @Parameter(description = "listening item") @Nullable String listeningItem,
            @Context SecurityContext securityContext) {
        var dialogContextBuilder = voiceManager.getDialogContextBuilder();
        if (sourceId != null) {
            AudioSource source = audioManager.getSource(sourceId);
            if (source == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Audio source not found");
            }
            dialogContextBuilder.withSource(source);
        }
        if (sttId != null) {
            STTService stt = voiceManager.getSTT(sttId);
            if (stt == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Speech-to-Text not found");
            }
            dialogContextBuilder.withSTT(stt);
        }
        if (ttsId != null) {
            TTSService tts = voiceManager.getTTS(ttsId);
            if (tts == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Text-to-Speech not found");
            }
            dialogContextBuilder.withTTS(tts);
        }
        if (voiceId != null) {
            Voice voice = getVoice(voiceId);
            if (voice == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Voice not found");
            }
            dialogContextBuilder.withVoice(voice);
        }
        if (hliIds != null) {
            List<HumanLanguageInterpreter> interpreters = voiceManager.getHLIsByIds(hliIds);
            if (interpreters.isEmpty()) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Interpreter not found");
            }
            dialogContextBuilder.withHLIs(interpreters);
        }
        if (sinkId != null) {
            AudioSink sink = audioManager.getSink(sinkId);
            if (sink == null) {
                return JSONResponse.createErrorResponse(Status.NOT_FOUND, "Audio sink not found");
            }
            dialogContextBuilder.withSink(sink);
        }
        try {
            DialogContext dialogContext = dialogContextBuilder.withLocale(localeService.getLocale(language)).build();
            if (!mayListen(securityContext, dialogContext.source())) {
                return JSONResponse.createErrorResponse(Status.FORBIDDEN, "Access denied");
            }
            voiceManager.listenAndAnswer(dialogContext);
            return Response.ok(null, MediaType.TEXT_PLAIN).build();
        } catch (IllegalStateException e) {
            return JSONResponse.createErrorResponse(Status.BAD_REQUEST, e.getMessage());
        }
    }

    /**
     * What is said to an audio source is done as the user of the source, so only that user and administrators may make
     * it listen. Anyone may if it has no user.
     */
    private boolean mayListen(SecurityContext securityContext, AudioSource source) {
        ToolCaller caller = caller(securityContext);
        String sourceUser = audioSourceUsers.getCaller(source).user();
        return caller.isAdmin() || sourceUser == null || sourceUser.equals(caller.user());
    }

    private static ToolCaller caller(SecurityContext securityContext) {
        Principal principal = securityContext.getUserPrincipal();
        Set<String> roles = Stream.of(Role.ADMIN, Role.USER).filter(securityContext::isUserInRole)
                .collect(Collectors.toSet());
        return new ToolCaller(ToolSource.MODEL, principal != null ? principal.getName() : null, roles, null);
    }

    private @Nullable Voice getVoice(String id) {
        return voiceManager.getAllVoices().stream().filter(voice -> voice.getUID().equals(id)).findAny().orElse(null);
    }
}
