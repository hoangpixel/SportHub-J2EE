package com.sporthub.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.Command;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.*;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/workflows/v2")
public class SeasonRegistrationV2Controller {
    private final ObjectProvider<SeasonWorkflowV2> seasons;
    private final ObjectProvider<RegistrationWorkflowV2> registrations;

    public SeasonRegistrationV2Controller(
            ObjectProvider<SeasonWorkflowV2> seasons,
            ObjectProvider<RegistrationWorkflowV2> registrations) {
        this.seasons = seasons;
        this.registrations = registrations;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ObjectProvider<com.sporthub.config.WorkflowRuntimeReady> readiness;

    @org.springframework.beans.factory.annotation.Autowired
    private ObjectProvider<com.sporthub.service.RegistrationDisplayNames> displayNames;

    public record Capabilities(boolean available, String protocol, String reason) {}

    @GetMapping("/capabilities")
    public ResponseEntity<Capabilities> capabilities(Authentication auth) {
        actor(auth);

        boolean available = readiness != null && readiness.getIfAvailable() != null;
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new Capabilities(
                                available,
                                "SEASON_REGISTRATION_V2",
                                available
                                        ? "VERIFIED_V2_SCHEMA"
                                        : "SCHEMA_ACCEPTANCE_AND_RUNTIME_PROMOTION_REQUIRED"));
    }

    @GetMapping("/sports/{sportId}/seasons")
    public SeasonWorkflowV2.SeasonPage seasons(
            Authentication auth,
            @PathVariable long sportId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        long actor = actor(auth);
        positive(sportId);
        return seasonWriter().list(actor, sportId, keyword, status, page, size);
    }

    @PostMapping("/sports/{sportId}/seasons")
    public SeasonWorkflowV2.Receipt create(
            Authentication auth, @PathVariable long sportId, @RequestBody JsonNode body) {
        long actor = actor(auth);
        positive(sportId);
        fields(body, "commandId", "number", "name", "startAt", "endAt");
        var command =
                new SeasonWorkflowV2.CreateCommand(
                        text(body, "commandId"),
                        sportId,
                        intValue(body, "number"),
                        text(body, "name"),
                        timestamp(body, "startAt"),
                        timestamp(body, "endAt"));
        return seasonWriter().create(actor, command);
    }

    @PostMapping("/sports/{sportId}/seasons/{seasonId}/{action:activate|close}")
    public SeasonWorkflowV2.Receipt transition(
            Authentication auth,
            @PathVariable long sportId,
            @PathVariable long seasonId,
            @PathVariable String action,
            @RequestBody JsonNode body) {
        long actor = actor(auth);
        positive(sportId);
        positive(seasonId);
        fields(body, "commandId", "expectedVersion");
        var command =
                new SeasonWorkflowV2.ActionCommand(
                        text(body, "commandId"), intValue(body, "expectedVersion"));
        var writer = seasonWriter();
        return action.equals("activate")
                ? writer.activate(actor, sportId, seasonId, command)
                : writer.close(actor, sportId, seasonId, command);
    }

    @GetMapping("/tournaments/{tournamentId}/registrations")
    public com.sporthub.service.RegistrationDisplayNames.Inventory inventory(
            Authentication auth,
            @PathVariable long tournamentId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        long actor = actor(auth);
        positive(tournamentId);
        var inventory = registrationWriter().inventory(actor, tournamentId, status, page, size);
        return displayNames.getObject().enrich(inventory);
    }

    @GetMapping("/tournaments/{tournamentId}/registrations/own")
    public RegistrationWorkflowV2.OwnRegistration own(
            Authentication auth, @PathVariable long tournamentId, @RequestParam long teamId) {
        long actor = actor(auth);
        positive(tournamentId);
        positive(teamId);
        return registrationWriter().own(actor, tournamentId, teamId);
    }

    @GetMapping("/tournaments/{tournamentId}/registration-preparation")
    public ResponseEntity<RegistrationWorkflowV2.Preparation> preparation(
            Authentication auth, @PathVariable long tournamentId, @RequestParam long teamId) {
        long actor = actor(auth);
        positive(tournamentId);
        positive(teamId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(registrationWriter().prepare(actor, tournamentId, teamId));
    }

    @GetMapping("/tournaments/{tournamentId}/registrations/{registrationId}/approval-preview")
    public com.sporthub.service.RegistrationDisplayNames.ApprovalPreview preview(
            Authentication auth,
            @PathVariable long tournamentId,
            @PathVariable long registrationId) {
        long actor = actor(auth);
        positive(tournamentId);
        positive(registrationId);
        var preview = registrationWriter().preview(actor, tournamentId, registrationId);
        return displayNames.getObject().enrichPreview(preview);
    }

    @GetMapping("/tournaments/{tournamentId}/registration-commands/{commandId}")
    public ResponseEntity<RegistrationWorkflowV2.NominationRecovery> recoverNomination(
            Authentication auth,
            @PathVariable long tournamentId,
            @PathVariable String commandId,
            @RequestParam long teamId) {
        long actor = actor(auth);
        positive(tournamentId);
        positive(teamId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        registrationWriter()
                                .recoverNomination(actor, tournamentId, teamId, commandId));
    }

    @PostMapping("/tournaments/{tournamentId}/registrations")
    public Object submit(
            Authentication auth, @PathVariable long tournamentId, @RequestBody JsonNode body) {
        long actor = actor(auth);
        positive(tournamentId);
        fields(body, "commandId", "teamId", "memberUserIds");
        var command =
                new Command(
                        text(body, "commandId"),
                        "SUBMIT",
                        tournamentId,
                        integer(body, "teamId"),
                        0,
                        members(body),
                        null);
        return registrationWriter().execute(actor, tournamentId, command);
    }

    @PostMapping(
            "/tournaments/{tournamentId}/registrations/{registrationId}/{action:amend|approve|reject}")
    public Object review(
            Authentication auth,
            @PathVariable long tournamentId,
            @PathVariable long registrationId,
            @PathVariable String action,
            @RequestBody JsonNode body) {
        long actor = actor(auth);
        positive(tournamentId);
        positive(registrationId);
        fields(
                body,
                action.equals("amend")
                        ? new String[] {"commandId", "expectedVersion", "memberUserIds"}
                        : action.equals("reject")
                                ? new String[] {"commandId", "expectedVersion", "reason"}
                                : new String[] {"commandId", "expectedVersion"});
        var command =
                new Command(
                        text(body, "commandId"),
                        action.toUpperCase(Locale.ROOT),
                        registrationId,
                        0,
                        integer(body, "expectedVersion"),
                        action.equals("amend") ? members(body) : List.of(),
                        action.equals("reject") ? text(body, "reason") : null);
        return registrationWriter().execute(actor, tournamentId, command);
    }

    @PostMapping("/tournaments/{tournamentId}/registration-close")
    public Object closeRegistration(
            Authentication auth, @PathVariable long tournamentId, @RequestBody JsonNode body) {
        long actor = actor(auth);
        positive(tournamentId);
        fields(body, "commandId", "expectedVersion");
        var command =
                new Command(
                        text(body, "commandId"),
                        "CLOSE_REGISTRATION",
                        tournamentId,
                        0,
                        integer(body, "expectedVersion"),
                        List.of(),
                        null);
        return registrationWriter().closeRegistration(actor, tournamentId, command);
    }

    @GetMapping("/sports/{sportId}/seasons/{seasonId}/terminal-preview")
    public Object terminalPreview(
            Authentication auth,
            @PathVariable long sportId,
            @PathVariable long seasonId,
            @RequestParam(defaultValue = "FINALIZE") String operation,
            @RequestParam(defaultValue = "false") boolean includeProjection,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (!java.util.Set.of("FINALIZE", "VOID").contains(operation))
            throw new IllegalArgumentException("INVALID_TERMINAL_OPERATION");
        if (includeProjection && operation.equals("FINALIZE"))
            return seasonWriter().finalizationPreview(actor(auth), sportId, seasonId, page, size);
        return seasonWriter()
                .terminalPreview(actor(auth), sportId, seasonId, operation.equals("FINALIZE"));
    }

    @GetMapping("/sports/{sportId}/seasons/{seasonId}/terminal-receipt")
    public SeasonWorkflowV2.Receipt terminalReceipt(
            Authentication auth,
            @PathVariable long sportId,
            @PathVariable long seasonId,
            @RequestParam String commandId) {
        return seasonWriter().terminalReceipt(actor(auth), sportId, seasonId, commandId);
    }

    @PostMapping("/sports/{sportId}/seasons/{seasonId}/finalize")
    public SeasonWorkflowV2.Receipt finalizeSeason(
            Authentication auth,
            @PathVariable long sportId,
            @PathVariable long seasonId,
            @RequestBody JsonNode body) {
        fields(body, "commandId", "expectedVersion", "evidenceFingerprint", "confirmation");
        return seasonWriter()
                .terminate(
                        actor(auth),
                        sportId,
                        seasonId,
                        text(body, "commandId"),
                        intValue(body, "expectedVersion"),
                        text(body, "evidenceFingerprint"),
                        text(body, "confirmation"),
                        null);
    }

    @PostMapping("/sports/{sportId}/seasons/{seasonId}/void")
    public SeasonWorkflowV2.Receipt voidSeason(
            Authentication auth,
            @PathVariable long sportId,
            @PathVariable long seasonId,
            @RequestBody JsonNode body) {
        fields(body, "commandId", "expectedVersion", "evidenceFingerprint", "reason");
        return seasonWriter()
                .terminate(
                        actor(auth),
                        sportId,
                        seasonId,
                        text(body, "commandId"),
                        intValue(body, "expectedVersion"),
                        text(body, "evidenceFingerprint"),
                        null,
                        text(body, "reason"));
    }

    private SeasonWorkflowV2 seasonWriter() {
        var writer = seasons.getIfAvailable();
        if (writer == null) throw unavailable();
        return writer;
    }

    private RegistrationWorkflowV2 registrationWriter() {
        var writer = registrations.getIfAvailable();
        if (writer == null) throw unavailable();
        return writer;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "WORKFLOW_RUNTIME_NOT_READY");
    }

    static long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0) throw new BadCredentialsException("AUTHENTICATION_REQUIRED");
        return user.getId();
    }

    static void positive(long id) {
        if (id <= 0) throw new IllegalArgumentException("INVALID_SCOPE");
    }

    static void fields(JsonNode body, String... expected) {
        if (body == null || !body.isObject()) throw new IllegalArgumentException("INVALID_BODY");
        var actual = new HashSet<String>();
        body.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(Set.of(expected)))
            throw new IllegalArgumentException("UNEXPECTED_FIELDS");
    }

    static String text(JsonNode body, String name) {
        var node = body.get(name);
        if (node == null || !node.isTextual() || node.textValue().length() > 1000)
            throw new IllegalArgumentException("INVALID_TEXT");
        return node.textValue();
    }

    static Instant timestamp(JsonNode body, String name) {
        try {
            return Instant.parse(text(body, name));
        } catch (java.time.DateTimeException invalid) {
            throw new IllegalArgumentException("INVALID_UTC_TIMESTAMP");
        }
    }

    static int intValue(JsonNode body, String name) {
        long value = integer(body, name);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException("INVALID_INTEGER_RANGE");
        return (int) value;
    }

    static long integer(JsonNode body, String name) {
        return number(body.get(name));
    }

    static long number(JsonNode value) {
        if (value == null
                || !(value.isIntegralNumber() && value.canConvertToLong()
                        || value.isTextual() && value.textValue().matches("[0-9]{1,19}")))
            throw new IllegalArgumentException("INVALID_INTEGER");
        try {
            return value.isTextual() ? Long.parseLong(value.textValue()) : value.longValue();
        } catch (NumberFormatException bad) {
            throw new IllegalArgumentException("INVALID_INTEGER");
        }
    }

    static List<Long> members(JsonNode body) {
        var node = body.get("memberUserIds");
        if (node == null || !node.isArray() || node.size() > 100)
            throw new IllegalArgumentException("INVALID_NOMINATIONS");
        var ids = new ArrayList<Long>();
        for (var value : node) ids.add(number(value));
        return ids;
    }
}
