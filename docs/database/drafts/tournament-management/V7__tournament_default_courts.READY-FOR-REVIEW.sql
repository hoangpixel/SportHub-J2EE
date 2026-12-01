-- V7 REVIEW CANDIDATE ONLY. Not a runtime migration. No execution/promotion authorized.
-- Existing V1-V6 and existing Tournament/Venue/Court data remain unchanged.
-- Composite identities prevent a selected Court moving to another Venue/Sport behind a default assignment.
ALTER TABLE tournaments ADD CONSTRAINT uk_tournament_location_identity UNIQUE (id,venue_id,sport_id);
ALTER TABLE courts ADD CONSTRAINT uk_court_location_identity UNIQUE (id,venue_id,sport_id);
CREATE TABLE tournament_default_courts (
    tournament_id BIGINT NOT NULL PRIMARY KEY,
    venue_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    court_id BIGINT NOT NULL,
    CONSTRAINT fk_default_court_tournament FOREIGN KEY (tournament_id,venue_id,sport_id) REFERENCES tournaments(id,venue_id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_default_court_identity FOREIGN KEY (court_id,venue_id,sport_id) REFERENCES courts(id,venue_id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
