-- Core baseline: 24 tables / 220 columns / 47 FK.
-- Reviewed source SHA256: 768658d3466323166d0c3a93e3d92af48234c6e46275be1cea480c05d90e3a1c
-- Consolidates existing Google/Support/Rank/Match core definitions; no source data.
-- Target authorization is enforced by SafeFlywayConfiguration BEFORE migrate/history creation.

CREATE TABLE `court_prices` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `day_of_week` int DEFAULT NULL,
  `effective_from` date DEFAULT NULL,
  `effective_to` date DEFAULT NULL,
  `price` decimal(12,2) NOT NULL,
  `status` varchar(30) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `court_id` bigint NOT NULL,
  `time_slot_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_court_prices_court` (`court_id`),
  KEY `idx_court_prices_time_slot` (`time_slot_id`),
  CONSTRAINT `court_prices_chk_1` CHECK (((`day_of_week` >= 1) and (`day_of_week` <= 7)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `court_schedules` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `close_time` time(6) NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `day_of_week` int NOT NULL,
  `is_active` bit(1) DEFAULT NULL,
  `open_time` time(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `court_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_court_schedules_court_day` (`court_id`,`day_of_week`),
  CONSTRAINT `court_schedules_chk_1` CHECK (((`day_of_week` >= 1) and (`day_of_week` <= 7)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `courts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `capacity` int DEFAULT NULL,
  `court_type` varchar(100) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `description` text,
  `image_url` varchar(500) DEFAULT NULL,
  `name` varchar(150) NOT NULL,
  `status` varchar(30) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `sport_id` bigint NOT NULL,
  `venue_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_courts_venue` (`venue_id`),
  KEY `idx_courts_sport` (`sport_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `match_participants` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `match_id` bigint NOT NULL,
  `rank_tier_after` varchar(30) DEFAULT NULL,
  `rank_tier_before` varchar(30) DEFAULT NULL,
  `rating_after` int DEFAULT NULL,
  `rating_before` int DEFAULT NULL,
  `rating_change` int NOT NULL,
  `result` enum('WIN','LOSS','DRAW') NOT NULL,
  `tournament_team_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_match_participant_match_user` (`match_id`,`user_id`),
  KEY `idx_match_participant_user` (`user_id`),
  KEY `idx_match_participant_team` (`tournament_team_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `matches` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actual_end_at` datetime(6) DEFAULT NULL,
  `actual_start_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `match_number` int NOT NULL,
  `next_match_slot` varchar(20) DEFAULT NULL,
  `rating_processed_at` datetime(6) DEFAULT NULL,
  `result_recorded_at` datetime(6) DEFAULT NULL,
  `scheduled_end_at` datetime(6) DEFAULT NULL,
  `scheduled_start_at` datetime(6) DEFAULT NULL,
  `status` varchar(30) DEFAULT NULL,
  `team1_score` int DEFAULT NULL,
  `team2_score` int DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `court_id` bigint DEFAULT NULL,
  `next_match_id` bigint DEFAULT NULL,
  `result_recorded_by` bigint DEFAULT NULL,
  `round_id` bigint NOT NULL,
  `tournament_team1_id` bigint DEFAULT NULL,
  `tournament_team2_id` bigint DEFAULT NULL,
  `tournament_id` bigint NOT NULL,
  `winner_tournament_team_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_matches_round_match_number` (`round_id`,`match_number`),
  KEY `idx_matches_court_schedule` (`court_id`,`scheduled_start_at`,`scheduled_end_at`),
  KEY `idx_matches_tournament` (`tournament_id`),
  KEY `idx_matches_round` (`round_id`),
  KEY `idx_matches_next_match` (`next_match_id`),
  KEY `FK2tqi9ywalspufwx643diiyw7v` (`result_recorded_by`),
  KEY `FKfw6mwemgqd1313202bwss0gwk` (`tournament_team1_id`),
  KEY `FKhnnn9ew76f4qqb8mjpjkmngfi` (`tournament_team2_id`),
  KEY `FKmmxefmy7q50kyv151r495ism3` (`winner_tournament_team_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `permissions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(50) NOT NULL,
  `description` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_permissions_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `role_permissions` (
  `permission_id` bigint NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`permission_id`,`role_id`),
  KEY `FKn5fotdgk8d1xvo8nav9uv3muc` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `roles` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(30) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_roles_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sports` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `default_match_duration_minutes` int NOT NULL,
  `description` varchar(500) DEFAULT NULL,
  `icon_url` varchar(500) DEFAULT NULL,
  `name` varchar(100) NOT NULL,
  `status` enum('ACTIVE','INACTIVE') NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK_tj61or3k005spbrx0lgjpwtde` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `support_contact_grants` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `reason` varchar(500) NOT NULL,
  `customer_id` bigint NOT NULL,
  `granted_by` bigint NOT NULL,
  `operator_id` bigint NOT NULL,
  `tournament_id` bigint DEFAULT NULL,
  `venue_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_support_contact` (`operator_id`,`customer_id`),
  KEY `FK1ywf3gl0j6ry8g2fchfcr5rwr` (`customer_id`),
  KEY `FK619yg1oubwsthrklghub7a5bv` (`granted_by`),
  KEY `FK7fjuq4cf1ci1jrj9ty5o4bh1s` (`tournament_id`),
  KEY `FKmxorv74exaw3t15t5vg1p0d5x` (`venue_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `support_conversation_events` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `event_type` varchar(30) NOT NULL,
  `new_assignee_id` bigint DEFAULT NULL,
  `new_status` varchar(30) DEFAULT NULL,
  `note` varchar(500) DEFAULT NULL,
  `old_assignee_id` bigint DEFAULT NULL,
  `old_status` varchar(30) DEFAULT NULL,
  `actor_user_id` bigint NOT NULL,
  `conversation_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_support_event_conversation` (`conversation_id`,`id`),
  KEY `FKq76axaa29s5ris7a9a3kvsdgr` (`actor_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `support_conversations` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `assigned_at` datetime(6) DEFAULT NULL,
  `closed_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `last_message_at` datetime(6) DEFAULT NULL,
  `resolved_at` datetime(6) DEFAULT NULL,
  `status` enum('OPEN','RESOLVED','CLOSED') NOT NULL,
  `subject` varchar(200) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `version` bigint DEFAULT NULL,
  `assigned_staff_id` bigint DEFAULT NULL,
  `customer_user_id` bigint NOT NULL,
  `initiated_by_user_id` bigint DEFAULT NULL,
  `tournament_id` bigint DEFAULT NULL,
  `venue_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_support_customer` (`customer_user_id`),
  KEY `idx_support_staff` (`assigned_staff_id`),
  KEY `idx_support_status` (`status`),
  KEY `FKjr8gm6d5k9789uvdpphaoeuo1` (`initiated_by_user_id`),
  KEY `FKaanr78pk5g9y2rbtktgtqupbc` (`tournament_id`),
  KEY `FKckmye105thbmgirym9scrwhde` (`venue_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `support_messages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `content` tinytext NOT NULL,
  `is_deleted` bit(1) NOT NULL,
  `edited_at` datetime(6) DEFAULT NULL,
  `message_type` enum('TEXT') NOT NULL,
  `sent_at` datetime(6) NOT NULL,
  `conversation_id` bigint NOT NULL,
  `sender_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_support_message_conversation` (`conversation_id`),
  KEY `idx_support_message_sender` (`sender_id`),
  KEY `idx_support_message_sent_at` (`sent_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `teams` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `description` text,
  `logo_url` varchar(500) DEFAULT NULL,
  `name` varchar(150) NOT NULL,
  `status` varchar(30) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `owner_user_id` bigint NOT NULL,
  `sport_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_teams_owner_user` (`owner_user_id`),
  KEY `idx_teams_sport` (`sport_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `time_slots` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `end_time` time(6) NOT NULL,
  `start_time` time(6) NOT NULL,
  `status` varchar(30) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_time_slots_start_end` (`start_time`,`end_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tournament_rounds` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `end_date` date DEFAULT NULL,
  `match_duration_minutes` int DEFAULT NULL,
  `name` varchar(100) DEFAULT NULL,
  `round_number` int NOT NULL,
  `start_date` date DEFAULT NULL,
  `status` varchar(30) DEFAULT NULL,
  `tournament_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tournament_rounds_tournament_round` (`tournament_id`,`round_number`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tournament_teams` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `registered_at` datetime(6) DEFAULT NULL,
  `registration_status` varchar(30) DEFAULT NULL,
  `seed_number` int DEFAULT NULL,
  `team_id` bigint NOT NULL,
  `tournament_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tournament_teams_tournament_team` (`tournament_id`,`team_id`),
  KEY `FKfdh1y15gds2l1e08j7qlhm9e2` (`team_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tournaments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `auto_generate_bracket` bit(1) NOT NULL,
  `bracket_type` varchar(30) NOT NULL,
  `break_duration_minutes` int NOT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `description` text,
  `end_date` date NOT NULL,
  `entry_fee` decimal(12,2) DEFAULT NULL,
  `match_duration_minutes` int DEFAULT NULL,
  `max_players_per_team` int DEFAULT NULL,
  `max_rating_points` int DEFAULT NULL,
  `max_teams` int DEFAULT NULL,
  `min_players_per_team` int DEFAULT NULL,
  `min_rating_points` int DEFAULT NULL,
  `name` varchar(200) NOT NULL,
  `rank_eligibility_rule` varchar(30) NOT NULL,
  `is_ranked` bit(1) NOT NULL,
  `registration_end` date DEFAULT NULL,
  `registration_start` date DEFAULT NULL,
  `start_date` date NOT NULL,
  `status` varchar(30) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint NOT NULL,
  `sport_id` bigint NOT NULL,
  `venue_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_tournaments_sport` (`sport_id`),
  KEY `idx_tournaments_venue` (`venue_id`),
  KEY `idx_tournaments_status` (`status`),
  KEY `FKg9th3w94s0c70bexogt0g3syw` (`created_by`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_auth_providers` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `provider` varchar(20) NOT NULL,
  `provider_subject` varchar(255) NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_auth_provider_subject` (`provider`,`provider_subject`),
  UNIQUE KEY `uk_auth_user_provider` (`user_id`,`provider`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_profiles` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) DEFAULT NULL,
  `avatar_url` varchar(255) DEFAULT NULL,
  `city` varchar(100) DEFAULT NULL,
  `date_of_birth` date DEFAULT NULL,
  `full_name` varchar(100) DEFAULT NULL,
  `gender` varchar(20) DEFAULT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_profiles_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_roles` (
  `role_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`role_id`,`user_id`),
  KEY `FKhfh9dx7w3ubf1co1vdev94g3f` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_sport_ranks` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `draws` int NOT NULL,
  `losses` int NOT NULL,
  `rank_tier` varchar(30) NOT NULL,
  `ranked_matches` int NOT NULL,
  `rating_points` int NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `wins` int NOT NULL,
  `sport_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rank_user_sport` (`user_id`,`sport_id`),
  KEY `idx_rank_leaderboard` (`sport_id`,`rating_points`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `email` varchar(100) NOT NULL,
  `password_hash` varchar(255) DEFAULT NULL,
  `status` enum('ACTIVE','INACTIVE') NOT NULL,
  `username` varchar(50) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_username` (`username`),
  UNIQUE KEY `uk_users_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `venues` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) NOT NULL,
  `city` varchar(100) DEFAULT NULL,
  `close_time` time(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `description` text,
  `district` varchar(100) DEFAULT NULL,
  `image_url` varchar(500) DEFAULT NULL,
  `latitude` decimal(10,7) DEFAULT NULL,
  `longitude` decimal(10,7) DEFAULT NULL,
  `name` varchar(200) NOT NULL,
  `open_time` time(6) DEFAULT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `status` varchar(30) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `ward` varchar(100) DEFAULT NULL,
  `owner_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKq22to1hxop8unjpmeawieega6` (`owner_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE `court_prices` ADD CONSTRAINT `FKb2ugocf4ltjitavypqvy5sby0` FOREIGN KEY (`time_slot_id`) REFERENCES `time_slots` (`id`);

ALTER TABLE `court_prices` ADD CONSTRAINT `FKnxe50j4uudt7180en0x57lp69` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`);

ALTER TABLE `court_schedules` ADD CONSTRAINT `FKng5egae5us8jm646ld017fxku` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`);

ALTER TABLE `courts` ADD CONSTRAINT `FKc588eogjvkwv2gfs9ulycwbk1` FOREIGN KEY (`venue_id`) REFERENCES `venues` (`id`);

ALTER TABLE `courts` ADD CONSTRAINT `FKl47nyo4h27u5jruxs7utlo0va` FOREIGN KEY (`sport_id`) REFERENCES `sports` (`id`);

ALTER TABLE `match_participants` ADD CONSTRAINT `fk_match_participants_match` FOREIGN KEY (`match_id`) REFERENCES `matches` (`id`);

ALTER TABLE `match_participants` ADD CONSTRAINT `fk_match_participants_tournament_team` FOREIGN KEY (`tournament_team_id`) REFERENCES `tournament_teams` (`id`);

ALTER TABLE `match_participants` ADD CONSTRAINT `FKm35d91t9ubp6okh30tqgtmb6i` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FK2tqi9ywalspufwx643diiyw7v` FOREIGN KEY (`result_recorded_by`) REFERENCES `users` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FK7tafcn2nqamuh4kq2fbhju8yc` FOREIGN KEY (`next_match_id`) REFERENCES `matches` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FK9at6y4yc6k2kbtmqxkkh9xi0u` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FKeeniokyjgo5k6rmhjujatn27i` FOREIGN KEY (`tournament_id`) REFERENCES `tournaments` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FKfw6mwemgqd1313202bwss0gwk` FOREIGN KEY (`tournament_team1_id`) REFERENCES `tournament_teams` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FKhnnn9ew76f4qqb8mjpjkmngfi` FOREIGN KEY (`tournament_team2_id`) REFERENCES `tournament_teams` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FKmmxefmy7q50kyv151r495ism3` FOREIGN KEY (`winner_tournament_team_id`) REFERENCES `tournament_teams` (`id`);

ALTER TABLE `matches` ADD CONSTRAINT `FKmtvwwbik21l08hnsk1sb5l4av` FOREIGN KEY (`round_id`) REFERENCES `tournament_rounds` (`id`);

ALTER TABLE `role_permissions` ADD CONSTRAINT `FKegdk29eiy7mdtefy5c7eirr6e` FOREIGN KEY (`permission_id`) REFERENCES `permissions` (`id`);

ALTER TABLE `role_permissions` ADD CONSTRAINT `FKn5fotdgk8d1xvo8nav9uv3muc` FOREIGN KEY (`role_id`) REFERENCES `roles` (`id`);

ALTER TABLE `support_contact_grants` ADD CONSTRAINT `FK1ywf3gl0j6ry8g2fchfcr5rwr` FOREIGN KEY (`customer_id`) REFERENCES `users` (`id`);

ALTER TABLE `support_contact_grants` ADD CONSTRAINT `FK619yg1oubwsthrklghub7a5bv` FOREIGN KEY (`granted_by`) REFERENCES `users` (`id`);

ALTER TABLE `support_contact_grants` ADD CONSTRAINT `FK7fjuq4cf1ci1jrj9ty5o4bh1s` FOREIGN KEY (`tournament_id`) REFERENCES `tournaments` (`id`);

ALTER TABLE `support_contact_grants` ADD CONSTRAINT `FK7xygoi92a7qo83e2fld2n1jo0` FOREIGN KEY (`operator_id`) REFERENCES `users` (`id`);

ALTER TABLE `support_contact_grants` ADD CONSTRAINT `FKmxorv74exaw3t15t5vg1p0d5x` FOREIGN KEY (`venue_id`) REFERENCES `venues` (`id`);

ALTER TABLE `support_conversation_events` ADD CONSTRAINT `FK5b3ig2wle998k5hcxi6mooqh0` FOREIGN KEY (`conversation_id`) REFERENCES `support_conversations` (`id`);

ALTER TABLE `support_conversation_events` ADD CONSTRAINT `FKq76axaa29s5ris7a9a3kvsdgr` FOREIGN KEY (`actor_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `support_conversations` ADD CONSTRAINT `FK9xfjj246nn0qkna2kstck2m9m` FOREIGN KEY (`customer_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `support_conversations` ADD CONSTRAINT `FKaanr78pk5g9y2rbtktgtqupbc` FOREIGN KEY (`tournament_id`) REFERENCES `tournaments` (`id`);

ALTER TABLE `support_conversations` ADD CONSTRAINT `FKckmye105thbmgirym9scrwhde` FOREIGN KEY (`venue_id`) REFERENCES `venues` (`id`);

ALTER TABLE `support_conversations` ADD CONSTRAINT `FKh4i2pyvngtr62f4vqtxa3tmla` FOREIGN KEY (`assigned_staff_id`) REFERENCES `users` (`id`);

ALTER TABLE `support_conversations` ADD CONSTRAINT `FKjr8gm6d5k9789uvdpphaoeuo1` FOREIGN KEY (`initiated_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `support_messages` ADD CONSTRAINT `FKmnjbe8u4i9wt1eyo43px15nvc` FOREIGN KEY (`conversation_id`) REFERENCES `support_conversations` (`id`);

ALTER TABLE `support_messages` ADD CONSTRAINT `FKt3x5f2qc7d89medr0xxslx982` FOREIGN KEY (`sender_id`) REFERENCES `users` (`id`);

ALTER TABLE `teams` ADD CONSTRAINT `FKc2kpkonbxgprdwilacrp2tkp8` FOREIGN KEY (`sport_id`) REFERENCES `sports` (`id`);

ALTER TABLE `teams` ADD CONSTRAINT `FKn246hj465ii5pgja5g4q8ktoy` FOREIGN KEY (`owner_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `tournament_rounds` ADD CONSTRAINT `FKogdi0xmnrcooq9e1rnge3mxfc` FOREIGN KEY (`tournament_id`) REFERENCES `tournaments` (`id`);

ALTER TABLE `tournament_teams` ADD CONSTRAINT `FKfdh1y15gds2l1e08j7qlhm9e2` FOREIGN KEY (`team_id`) REFERENCES `teams` (`id`);

ALTER TABLE `tournament_teams` ADD CONSTRAINT `FKkbbpiasv8aqbh6uwc1m0wlvw4` FOREIGN KEY (`tournament_id`) REFERENCES `tournaments` (`id`);

ALTER TABLE `tournaments` ADD CONSTRAINT `FKfbejtwetlh64k4r8qx57modfw` FOREIGN KEY (`venue_id`) REFERENCES `venues` (`id`);

ALTER TABLE `tournaments` ADD CONSTRAINT `FKg9th3w94s0c70bexogt0g3syw` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`);

ALTER TABLE `tournaments` ADD CONSTRAINT `FKtfww9ee33aoy7mkoohd1t3d1o` FOREIGN KEY (`sport_id`) REFERENCES `sports` (`id`);

ALTER TABLE `user_auth_providers` ADD CONSTRAINT `FK36nn9pmlugyb6c34h3vakuai` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `user_profiles` ADD CONSTRAINT `FKjcad5nfve11khsnpwj1mv8frj` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `user_roles` ADD CONSTRAINT `FKh8ciramu9cc9q3qcqiv4ue8a6` FOREIGN KEY (`role_id`) REFERENCES `roles` (`id`);

ALTER TABLE `user_roles` ADD CONSTRAINT `FKhfh9dx7w3ubf1co1vdev94g3f` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `user_sport_ranks` ADD CONSTRAINT `FK1aw9wr8cqdfn62c9hfa8hx7vw` FOREIGN KEY (`sport_id`) REFERENCES `sports` (`id`);

ALTER TABLE `user_sport_ranks` ADD CONSTRAINT `FK7o7uguh4exws50b0g42u14lje` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `venues` ADD CONSTRAINT `FKq22to1hxop8unjpmeawieega6` FOREIGN KEY (`owner_id`) REFERENCES `users` (`id`);
