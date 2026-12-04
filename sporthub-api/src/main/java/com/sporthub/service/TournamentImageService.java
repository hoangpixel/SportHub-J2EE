package com.sporthub.service;

import com.sporthub.config.TournamentImageMigration;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import java.net.URI;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

@Service
public class TournamentImageService {
    private final JdbcTemplate jdbc;
    private final TournamentManagementService management;
    private final AzureBlobStorageService storage;

    public TournamentImageService(
            JdbcTemplate jdbc,
            TournamentManagementService management,
            AzureBlobStorageService storage) {
        this.jdbc = jdbc;
        this.management = management;
        this.storage = storage;
    }

    public record Image(String bannerUrl, String venueImageUrl, String imageUrl, long version) {}

    public record Update(String imageUrl, long expectedVersion) {
        public Update {
            if (expectedVersion < 0) throw new IllegalArgumentException("INVALID_IMAGE_VERSION");
            imageUrl = validateUrl(imageUrl);
        }
    }

    public static String validateUrl(String value) {
        if (value == null || value.isBlank()) return null;
        String text = value.strip();
        if (text.length() > 1000) throw new IllegalArgumentException("INVALID_IMAGE_URL");
        try {
            var u = URI.create(text);
            if (!Set.of("http", "https").contains(u.getScheme())
                    || u.getHost() == null
                    || u.getUserInfo() != null) throw new IllegalArgumentException();
        } catch (Exception e) {
            throw new IllegalArgumentException("INVALID_IMAGE_URL");
        }
        return text;
    }

    private boolean installed() {
        return Integer.valueOf(1)
                .equals(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='tournament_images'",
                                Integer.class));
    }

    @Transactional(readOnly = true)
    public Image read(long actor, long id) {
        management.detail(actor, id);
        return readImage(id);
    }

    private Image readImage(long id) {
        var venue =
                jdbc.query(
                        "SELECT v.image_url FROM tournaments t LEFT JOIN venues v ON v.id=t.venue_id WHERE t.id=?",
                        (rs, n) -> rs.getString(1),
                        id);
        if (venue.isEmpty()) throw new ResourceNotFoundException("Tournament not found");
        String own = null;
        long version = 0;
        if (installed()) {
            var rows =
                    jdbc.query(
                            "SELECT image_url,version FROM tournament_images WHERE tournament_id=?",
                            (rs, n) -> new Image(rs.getString(1), null, null, rs.getLong(2)),
                            id);
            if (!rows.isEmpty()) {
                own = rows.getFirst().bannerUrl();
                version = rows.getFirst().version();
            }
        }
        String fallback = venue.getFirst();
        return new Image(own, fallback, own != null ? own : fallback, version);
    }

    @Transactional(readOnly = true)
    public Map<Long, String> banners(Collection<Long> ids) {
        if (ids.isEmpty() || !installed()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var result = new HashMap<Long, String>();
        jdbc.query(
                "SELECT tournament_id,image_url FROM tournament_images WHERE image_url IS NOT NULL AND tournament_id IN ("
                        + placeholders
                        + ")",
                rs -> {
                    result.put(rs.getLong(1), rs.getString(2));
                },
                ids.toArray());
        return result;
    }

    @Transactional
    public Image save(long actor, long id, Update request) {
        management.requireOperationalWrite(actor);
        TournamentImageMigration.verify(jdbc);
        if (jdbc.queryForList("SELECT id FROM tournaments WHERE id=? FOR UPDATE", Long.class, id)
                .isEmpty()) throw new ResourceNotFoundException("Tournament not found");
        Image current = readImage(id);
        if (Objects.equals(current.bannerUrl(), request.imageUrl())) return current;
        if (current.version() != request.expectedVersion())
            throw new ConflictException("STALE_TOURNAMENT_IMAGE");
        if (current.version() == 0)
            jdbc.update(
                    "INSERT INTO tournament_images(tournament_id,image_url,version,updated_by,updated_at) VALUES (?,?,1,?,UTC_TIMESTAMP(6))",
                    id,
                    request.imageUrl(),
                    actor);
        else if (jdbc.update(
                        "UPDATE tournament_images SET image_url=?,version=version+1,updated_by=?,updated_at=UTC_TIMESTAMP(6) WHERE tournament_id=? AND version=?",
                        request.imageUrl(),
                        actor,
                        id,
                        current.version())
                != 1) throw new ConflictException("STALE_TOURNAMENT_IMAGE");
        return readImage(id);
    }

    @Transactional
    public String upload(long actor, MultipartFile file) {
        management.requireOperationalWrite(actor);
        validateFile(file);
        try {
            return storage.uploadImage(file, "tournaments/" + actor);
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "IMAGE_STORAGE_UNAVAILABLE");
        }
    }

    static void validateFile(MultipartFile file) {
        if (file == null
                || file.isEmpty()
                || file.getSize() > 5 * 1024 * 1024
                || !Set.of("image/jpeg", "image/png", "image/webp")
                        .contains(String.valueOf(file.getContentType())))
            throw new IllegalArgumentException("INVALID_IMAGE_FILE");
        try (var input = file.getInputStream()) {
            byte[] b = input.readNBytes(12);
            boolean valid =
                    switch (file.getContentType()) {
                        case "image/png" ->
                                b.length >= 8
                                        && Arrays.equals(
                                                Arrays.copyOf(b, 8),
                                                new byte[] {
                                                    (byte) 137, 80, 78, 71, 13, 10, 26, 10
                                                });
                        case "image/jpeg" ->
                                b.length >= 3
                                        && (b[0] & 255) == 255
                                        && (b[1] & 255) == 216
                                        && (b[2] & 255) == 255;
                        case "image/webp" ->
                                b.length == 12
                                        && new String(
                                                        b,
                                                        0,
                                                        4,
                                                        java.nio.charset.StandardCharsets.US_ASCII)
                                                .equals("RIFF")
                                        && new String(
                                                        b,
                                                        8,
                                                        4,
                                                        java.nio.charset.StandardCharsets.US_ASCII)
                                                .equals("WEBP");
                        default -> false;
                    };
            if (!valid) throw new IllegalArgumentException("INVALID_IMAGE_FILE");
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("INVALID_IMAGE_FILE");
        }
    }
}
