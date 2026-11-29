-- Schema dependencies of checkpointed Team/Registration/Roster only.
-- Existing teams/registrations remain legacy: no invented captain, rank snapshot or approval.
ALTER TABLE tournament_teams
 ADD COLUMN submitted_by BIGINT NULL,
 ADD COLUMN team_name_snapshot VARCHAR(150) NULL,
 ADD COLUMN registration_policy_version VARCHAR(100) NULL,
 ADD COLUMN roster_locked_at DATETIME(6) NULL,
 ADD COLUMN reviewed_by BIGINT NULL,
 ADD COLUMN reviewed_at DATETIME(6) NULL,
 ADD COLUMN decision_reason VARCHAR(500) NULL,
 ADD CONSTRAINT fk_registration_submitter FOREIGN KEY(submitted_by) REFERENCES users(id);

CREATE TABLE IF NOT EXISTS team_members (
    id bigint not null auto_increment,
    joined_at datetime(6) not null,
    member_role enum ('CAPTAIN','MEMBER') not null,
    team_id bigint not null,
    user_id bigint not null,
    primary key (id),
    constraint uk_team_members_team_user unique (team_id, user_id),
    constraint FKtgca08el3ofisywcf11f0f76t foreign key (team_id) references teams (id),
    constraint FKee8x7x5026imwmma9kndkxs36 foreign key (user_id) references users (id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS tournament_team_members (
    id bigint not null auto_increment,
    rank_calculated_at datetime(6) not null,
    rank_code_snapshot varchar(50) not null,
    rank_version_snapshot varchar(100) not null,
    rating_points_snapshot integer not null,
    username_snapshot varchar(50) not null,
    tournament_team_id bigint not null,
    user_id bigint not null,
    primary key (id),
    constraint uk_tournament_roster_user unique (tournament_team_id, user_id),
    constraint FKneyg026fv3yp2ee06gc7tfgm5 foreign key (tournament_team_id) references tournament_teams (id),
    constraint FKpfmec4bvnm9c2u1slovfb982o foreign key (user_id) references users (id)
) ENGINE=InnoDB;

