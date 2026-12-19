-- READY-FOR-REVIEW SOURCE ONLY: NOT APPROVED/APPLIED. Owner review required before promotion.
-- NOT a runtime Flyway resource. Requires approved V5. No INSERT/backfill/reset or baseline repair.
-- Parent alternate keys preserve the full user/sport identity, not merely the surrogate Rank ID.
-- All IDs BIGINT signed; initial_rating INT signed (negative IRON allowed).
-- UTC DATETIME(6) requires application/session UTC handling; CHECK enforcement needs MySQL >= 8.0.16.
ALTER TABLE user_sport_ranks
    ADD CONSTRAINT uk_rank_identity UNIQUE (id, user_id, sport_id);

CREATE TABLE user_season_enrollments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    season_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    user_sport_rank_id BIGINT NOT NULL,
    activation_version INT NOT NULL,
    initial_rating INT NOT NULL,
    initial_rank_tier VARCHAR(30) NOT NULL,
    baseline_ranked_matches INT NOT NULL,
    baseline_wins INT NOT NULL,
    baseline_losses INT NOT NULL,
    baseline_draws INT NOT NULL,
    enrollment_source VARCHAR(30) NOT NULL,
    enrolled_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_season_enrollment_user UNIQUE (season_id, user_id),
    INDEX idx_enrollment_season_sport (season_id, sport_id),
    INDEX idx_enrollment_rank_identity (user_sport_rank_id, user_id, sport_id),
    INDEX idx_enrollment_user (user_id),
    CONSTRAINT fk_enrollment_season FOREIGN KEY (season_id, sport_id) REFERENCES rank_seasons(id, sport_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_enrollment_rank FOREIGN KEY (user_sport_rank_id, user_id, sport_id)
        REFERENCES user_sport_ranks(id, user_id, sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_enrollment_user FOREIGN KEY (user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_enrollment_counters CHECK (baseline_ranked_matches >= 0 AND baseline_wins >= 0
        AND baseline_losses >= 0 AND baseline_draws >= 0 AND CAST(baseline_ranked_matches AS SIGNED) =
            CAST(baseline_wins AS SIGNED) + CAST(baseline_losses AS SIGNED) + CAST(baseline_draws AS SIGNED)),
    CONSTRAINT ck_enrollment_source CHECK
        ((BINARY enrollment_source IN ('FRESH_START','NEW_RANK') AND baseline_ranked_matches = 0)
            OR (BINARY enrollment_source = 'LEGACY_CARRY_FORWARD' AND baseline_ranked_matches > 0)),
    CONSTRAINT ck_enrollment_version CHECK (activation_version > 0),
    CONSTRAINT ck_enrollment_time CHECK (created_at = enrolled_at),
    CONSTRAINT ck_enrollment_tier CHECK (BINARY initial_rank_tier = CASE
        WHEN initial_rating < 100 THEN 'IRON' WHEN initial_rating < 200 THEN 'BRONZE'
        WHEN initial_rating < 300 THEN 'SILVER' WHEN initial_rating < 400 THEN 'GOLD'
        WHEN initial_rating < 500 THEN 'PLATINUM' WHEN initial_rating < 600 THEN 'EMERALD'
        WHEN initial_rating < 700 THEN 'DIAMOND' WHEN initial_rating < 800 THEN 'MASTER'
        WHEN initial_rating < 900 THEN 'GRANDMASTER' ELSE 'CHALLENGER' END)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
-- REVIEW: immutable UPDATE protection matches .NET; no DELETE trigger is asserted here.
-- DELETE is not prevented by the baseline trigger or outbound FKs. Owner must review runtime
-- DB privileges (no baseline DELETE) and J7 writer surface; no automatic cleanup/delete API.
CREATE TRIGGER tr_season_enrollment_immutable BEFORE UPDATE ON user_season_enrollments FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Season enrollment baseline is immutable';
END$$

-- REVIEW: J7 activation inserts FRESH/LEGACY while UPCOMING then advances version/proof atomically.
-- Explicit rank creation can only insert NEW_RANK against the current ACTIVE version/proof.
CREATE TRIGGER tr_season_enrollment_insert BEFORE INSERT ON user_season_enrollments FOR EACH ROW
BEGIN
    IF NOT EXISTS (SELECT 1 FROM rank_seasons s WHERE s.id = NEW.season_id AND s.sport_id = NEW.sport_id
        AND NEW.enrolled_at >= s.start_at AND NEW.enrolled_at < s.end_at
        AND ((s.status = 'UPCOMING' AND NEW.enrollment_source IN ('FRESH_START','LEGACY_CARRY_FORWARD')
                AND NEW.activation_version = s.version + 1)
            OR (s.status = 'ACTIVE' AND NEW.enrollment_source = 'NEW_RANK'
                AND NEW.activation_version = s.version AND s.enrollment_activated_at IS NOT NULL
                AND NEW.enrolled_at >= s.enrollment_activated_at))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Enrollment requires activation or an ACTIVE proven new rank';
    END IF;
END$$
DELIMITER ;
