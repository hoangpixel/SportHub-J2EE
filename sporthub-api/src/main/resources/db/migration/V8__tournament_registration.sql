CREATE TABLE team_members (
    team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    team_role VARCHAR(30) NOT NULL DEFAULT 'MEMBER',
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    PRIMARY KEY (team_id, user_id),
    FOREIGN KEY (team_id) REFERENCES teams(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);

INSERT INTO team_members (team_id, user_id, team_role)
SELECT id, owner_user_id, 'CAPTAIN' FROM teams;

ALTER TABLE tournament_teams ADD COLUMN nominated_by BIGINT;
ALTER TABLE tournament_teams ADD COLUMN reviewed_by BIGINT;
ALTER TABLE tournament_teams ADD COLUMN reviewed_at DATETIME(6);
ALTER TABLE tournament_teams ADD COLUMN roster_frozen_at DATETIME(6);
ALTER TABLE tournament_teams ADD COLUMN roster_count INT;
ALTER TABLE tournament_teams ADD COLUMN roster_hash VARCHAR(64);
ALTER TABLE tournament_teams ADD FOREIGN KEY (nominated_by) REFERENCES users(id);
ALTER TABLE tournament_teams ADD FOREIGN KEY (reviewed_by) REFERENCES users(id);

CREATE TABLE tournament_roster_nominations (
    tournament_team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    nominated_by BIGINT NOT NULL,
    nominated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tournament_team_id, user_id),
    FOREIGN KEY (tournament_team_id) REFERENCES tournament_teams(id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (nominated_by) REFERENCES users(id)
);

CREATE TABLE tournament_team_members (
    tournament_team_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating_points_snapshot INT NOT NULL,
    rank_tier_snapshot VARCHAR(30) NOT NULL,
    registered_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tournament_team_id, user_id),
    UNIQUE (tournament_id, user_id),
    FOREIGN KEY (tournament_team_id) REFERENCES tournament_teams(id),
    FOREIGN KEY (tournament_id) REFERENCES tournaments(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);
