package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthubrank.persistence.RankPersistenceException;
import com.sporthubrank.persistence.SportRankBackfill;
import java.util.function.Supplier;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@Import(SportRankBackfill.class)
@RequestMapping("/api/admin/sports/{sportId}/rank-backfill")
@PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
public class SportRankBackfillController {
    private final SportRankBackfill backfill;

    public SportRankBackfillController(SportRankBackfill backfill) {
        this.backfill = backfill;
    }

    public record Request(String fingerprint) {}

    @GetMapping("/preview")
    public ResponseEntity<?> preview(Authentication auth, @PathVariable long sportId) {
        return respond(() -> backfill.preview(actor(auth, sportId), sportId));
    }

    @PostMapping
    public ResponseEntity<?> apply(Authentication auth, @PathVariable long sportId, @RequestBody Request request) {
        return respond(() -> {
            long actor = actor(auth, sportId);
            if (request == null || request.fingerprint() == null || !request.fingerprint().matches("[A-F0-9]{64}"))
                throw new IllegalArgumentException("INVALID_FINGERPRINT");
            return backfill.apply(actor, sportId, request.fingerprint());
        });
    }

    private static long actor(Authentication auth, long sportId) {
        if (sportId <= 0) throw new IllegalArgumentException("INVALID_SPORT");
        return SeasonRegistrationV2Controller.actor(auth);
    }

    private static ResponseEntity<?> respond(Supplier<?> action) {
        try {
            return ResponseEntity.ok(action.get());
        } catch (BadCredentialsException failure) {
            return error(401, "RANK_BACKFILL_AUTHENTICATION_REQUIRED");
        } catch (SecurityException failure) {
            return error(403, "RANK_BACKFILL_FORBIDDEN");
        } catch (ResourceNotFoundException failure) {
            return error(404, "SPORT_OR_ACCOUNT_NOT_FOUND");
        } catch (IllegalArgumentException failure) {
            return error(400, "INVALID_RANK_BACKFILL_REQUEST");
        } catch (ConflictException failure) {
            return error(409, failure.getMessage());
        } catch (RankPersistenceException failure) {
            return switch (failure.kind()) {
                case DUPLICATE_KEY, CONSTRAINT -> error(409, "RANK_BACKFILL_CONSTRAINT");
                case DEADLOCK, LOCK_TIMEOUT -> error(503, "RANK_BACKFILL_BUSY");
                default -> error(503, "RANK_BACKFILL_UNAVAILABLE");
            };
        } catch (IllegalStateException | DataAccessException failure) {
            return error(503, "RANK_BACKFILL_UNAVAILABLE");
        }
    }

    private static ResponseEntity<ErrorResponse> error(int status, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, message));
    }
}
