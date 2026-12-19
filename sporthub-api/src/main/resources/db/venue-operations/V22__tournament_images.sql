CREATE TABLE tournament_images (
    tournament_id BIGINT NOT NULL,
    image_url VARCHAR(1000) NULL,
    version BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tournament_id),
    CONSTRAINT fk_tournament_image_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments(id),
    CONSTRAINT fk_tournament_image_actor FOREIGN KEY (updated_by) REFERENCES users(id),
    CONSTRAINT ck_tournament_image_version CHECK (version > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
