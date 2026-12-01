-- V12 candidate ONLY. Outside runtime Flyway selection. No execution authorization.
-- Genuine Season binding in rank_season_id for both modes; only RANKED allocates ranked result_sequence.
-- UNRANKED history uses immutable command/selection/receipt evidence, NEVER fabricated Elo history.
ALTER TABLE matches DROP CHECK ck_match_season_provenance,
 ADD CONSTRAINT ck_match_season_provenance CHECK ((rank_season_id IS NULL AND start_version IS NULL AND policy_id IS NULL AND result_sequence IS NULL)
 OR (rank_season_id IS NOT NULL AND start_version IS NOT NULL AND start_version>1 AND policy_id IS NOT NULL
  AND ((BINARY policy_id='RANK_SEASON_MATCH_V1' AND (result_sequence IS NULL OR result_sequence>0))
   OR (BINARY policy_id='UNRANKED_SEASON_MATCH_V1' AND result_sequence IS NULL AND rating_processed_at IS NULL))));

DROP TRIGGER tr_result_actual_insert;
DROP TRIGGER tr_result_qualification_insert;
DROP TRIGGER tr_result_effect_insert;
DROP TRIGGER tr_result_match_guard;
DROP TRIGGER tr_result_state_update;
DROP TRIGGER tr_result_receipt_insert;
DROP TRIGGER tr_result_participant_insert;
DROP TRIGGER tr_fair_play_report_insert;

DELIMITER $$
CREATE TRIGGER tr_result_actual_insert BEFORE INSERT ON tournament_match_actual_players FOR EACH ROW
BEGIN
 IF NOT EXISTS(SELECT 1 FROM tournament_match_commands c
  JOIN tournament_official_entries e ON e.tournament_team_id=NEW.entry_id AND e.tournament_id=c.tournament_id
  JOIN tournament_approved_rosters h ON h.request_id=e.request_id AND h.capture_state='FROZEN'
  JOIN tournament_approved_players p ON p.request_id=h.request_id AND p.user_id=NEW.user_id
  JOIN users u ON u.id=p.user_id AND BINARY u.status='ACTIVE'
  WHERE c.command_id=NEW.command_id AND c.operation='RESULT' AND e.request_id=NEW.request_id
  AND p.tournament_id=c.tournament_id AND p.sport_id=c.sport_id AND p.season_id=c.season_id
  AND NEW.entry_id=CASE NEW.side WHEN 'TEAM1' THEN c.team1_entry_id ELSE c.team2_entry_id END
  AND p.membership_generation>0 AND p.is_ranked=h.is_ranked AND p.is_ranked=(SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)
  AND ((p.is_ranked=1 AND p.rank_id IS NOT NULL AND p.enrollment_id IS NOT NULL)
   OR (p.is_ranked=0 AND p.rank_id IS NULL AND p.enrollment_id IS NULL AND p.rating_points IS NULL AND p.rank_tier IS NULL))
  AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id=c.command_id))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 actual player must reference original frozen approved evidence'; END IF;
END$$
CREATE TRIGGER tr_result_qualification_insert BEFORE INSERT ON tournament_match_qualifications FOR EACH ROW
BEGIN
 IF NOT EXISTS(SELECT 1 FROM tournament_match_commands c JOIN tournament_start_qualifiers q ON q.tournament_id=c.tournament_id
  WHERE c.command_id=NEW.result_command_id AND c.operation='RESULT' AND c.tournament_id=NEW.tournament_id
  AND q.qualifier_number=NEW.qualifier_number
  AND EXISTS(SELECT 1 FROM tournament_start_fixtures cf JOIN matches cm ON cm.id=cf.match_id WHERE cf.match_id=c.match_id AND cf.stage='GROUP' AND cm.status='COMPLETED' AND cm.rank_season_id=c.season_id AND (((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=1 AND cm.result_sequence>0 AND cm.rating_processed_at IS NOT NULL AND BINARY cm.policy_id='RANK_SEASON_MATCH_V1') OR ((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=0 AND cm.result_sequence IS NULL AND cm.rating_processed_at IS NULL AND BINARY cm.policy_id='UNRANKED_SEASON_MATCH_V1')))
  AND EXISTS(SELECT 1 FROM tournament_start_fixtures gf WHERE gf.tournament_id=q.tournament_id AND gf.stage='GROUP')
  AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id=c.command_id)
  AND (q.group_number IS NULL OR EXISTS(SELECT 1 FROM tournament_start_group_members g WHERE g.tournament_id=q.tournament_id AND g.group_number=q.group_number AND g.entry_id=NEW.entry_id))
  AND NOT EXISTS(SELECT 1 FROM tournament_start_fixtures f JOIN matches m ON m.id=f.match_id
   WHERE f.tournament_id=q.tournament_id AND f.stage='GROUP' AND (q.group_number IS NULL OR f.group_number=q.group_number)
   AND (m.status<>'COMPLETED' OR m.result_recorded_at IS NULL OR
    (m.id<>c.match_id AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r JOIN tournament_match_commands rc ON rc.command_id=r.command_id WHERE rc.match_id=m.id AND rc.operation='RESULT')))))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 qualification requires complete same-generation group evidence'; END IF;
END$$
CREATE TRIGGER tr_result_effect_insert BEFORE INSERT ON tournament_match_progressions FOR EACH ROW
BEGIN
 IF NOT EXISTS(SELECT 1 FROM tournament_match_commands c JOIN matches m ON m.id=c.match_id
  JOIN tournament_start_sources x ON x.tournament_id=c.tournament_id
  JOIN tournament_match_commands a ON a.command_id=NEW.assignment_command_id
  JOIN matches destination ON destination.id=a.match_id
  WHERE c.command_id=NEW.source_result_command_id AND c.operation='RESULT' AND c.tournament_id=NEW.tournament_id
  AND m.status='COMPLETED' AND m.result_recorded_at IS NOT NULL AND m.rank_season_id=c.season_id AND (((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=1 AND m.rating_processed_at IS NOT NULL AND m.result_sequence>0 AND BINARY m.policy_id='RANK_SEASON_MATCH_V1') OR ((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=0 AND m.rating_processed_at IS NULL AND m.result_sequence IS NULL AND BINARY m.policy_id='UNRANKED_SEASON_MATCH_V1'))
  AND x.fixture_number=NEW.destination_fixture AND x.slot=NEW.slot AND x.kind<>'Entrant'
  AND a.operation='ASSIGN' AND a.parent_result_command_id=c.command_id AND a.tournament_id=c.tournament_id AND a.fixture_number=x.fixture_number
  AND a.start_command_id=c.start_command_id AND a.generation_fingerprint=c.generation_fingerprint
  AND destination.status IN ('CREATED','SCHEDULED') AND (CASE NEW.slot WHEN 'TEAM1' THEN destination.tournament_team1_id ELSE destination.tournament_team2_id END) IS NULL
  AND NEW.entry_id=CASE NEW.slot WHEN 'TEAM1' THEN a.team1_entry_id ELSE a.team2_entry_id END
  AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id IN (c.command_id,a.command_id))
  AND ((x.kind='Winner' AND x.source_fixture=c.fixture_number AND NEW.entry_id=m.winner_tournament_team_id)
   OR (x.kind='Loser' AND x.source_fixture=c.fixture_number AND m.winner_tournament_team_id IS NOT NULL AND NEW.entry_id=CASE WHEN m.winner_tournament_team_id=m.tournament_team1_id THEN m.tournament_team2_id ELSE m.tournament_team1_id END)
   OR (x.kind='Qualification' AND EXISTS(SELECT 1 FROM tournament_match_qualifications q WHERE q.tournament_id=x.tournament_id AND q.qualifier_number=x.qualifier_number AND q.entry_id=NEW.entry_id AND q.result_command_id=c.command_id))))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 progression must own vacant original destination and proven result'; END IF;
END$$
CREATE TRIGGER tr_result_match_guard BEFORE UPDATE ON matches FOR EACH ROW
BEGIN
 DECLARE cid CHAR(36); DECLARE op VARCHAR(12); DECLARE at_time DATETIME(6); DECLARE ranked_mode BOOLEAN;
 SET ranked_mode=(SELECT is_ranked FROM tournaments WHERE id=OLD.tournament_id);
 IF EXISTS(SELECT 1 FROM tournament_start_fixtures f JOIN tournament_starts s ON s.tournament_id=f.tournament_id WHERE f.match_id=OLD.id AND s.capture_state='FROZEN') THEN
  IF NOT (NEW.id=OLD.id AND NEW.tournament_id=OLD.tournament_id AND NEW.round_id=OLD.round_id AND NEW.match_number=OLD.match_number
   AND (NEW.next_match_id <=> OLD.next_match_id) AND (NEW.next_match_slot <=> OLD.next_match_slot) AND (NEW.created_at <=> OLD.created_at))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 immutable START topology'; END IF;
  SET cid=(SELECT c.command_id FROM tournament_match_commands c JOIN tournament_match_states s ON s.match_id=c.match_id AND s.version=c.expected_version
   WHERE c.match_id=OLD.id AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id=c.command_id));
  IF cid IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 prepared versioned command required'; END IF;
  SELECT operation,occurred_at INTO op,at_time FROM tournament_match_commands WHERE command_id=cid;
  IF NOT EXISTS(SELECT 1 FROM tournament_match_commands c WHERE c.command_id=cid AND (NEW.tournament_team1_id <=> c.team1_entry_id) AND (NEW.tournament_team2_id <=> c.team2_entry_id))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 command participant sides mismatch'; END IF;
  IF op<>'ASSIGN' AND (NOT (NEW.tournament_team1_id <=> OLD.tournament_team1_id) OR NOT (NEW.tournament_team2_id <=> OLD.tournament_team2_id))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 only derived assignment changes entries'; END IF;
  IF op<>'SCHEDULE' AND (NOT (NEW.court_id <=> OLD.court_id) OR NOT (NEW.scheduled_start_at <=> OLD.scheduled_start_at) OR NOT (NEW.scheduled_end_at <=> OLD.scheduled_end_at))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 schedule changes need schedule command'; END IF;
  IF op<>'START' AND (NOT (NEW.actual_start_at <=> OLD.actual_start_at) OR NOT (NEW.rank_season_id <=> OLD.rank_season_id) OR NOT (NEW.start_version <=> OLD.start_version) OR NOT (NEW.policy_id <=> OLD.policy_id))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 START provenance is immutable'; END IF;
  IF op<>'RESULT' AND (NOT (NEW.actual_end_at <=> OLD.actual_end_at) OR NOT (NEW.team1_score <=> OLD.team1_score) OR NOT (NEW.team2_score <=> OLD.team2_score)
   OR NOT (NEW.winner_tournament_team_id <=> OLD.winner_tournament_team_id) OR NOT (NEW.result_recorded_at <=> OLD.result_recorded_at)
   OR NOT (NEW.rating_processed_at <=> OLD.rating_processed_at) OR NOT (NEW.result_recorded_by <=> OLD.result_recorded_by) OR NOT (NEW.result_sequence <=> OLD.result_sequence))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 result changes need RESULT command'; END IF;
  IF op='SCHEDULE' AND NOT EXISTS(SELECT 1 FROM tournament_match_commands c WHERE c.command_id=cid AND OLD.status IN ('CREATED','SCHEDULED') AND NEW.status='SCHEDULED'
   AND NEW.court_id=c.court_id AND NEW.scheduled_start_at=c.scheduled_start_at AND NEW.scheduled_end_at=c.scheduled_end_at)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 invalid schedule transition'; END IF;
  -- Existing coordinator flushes lifecycle first, then native Season provenance in this SAME command.
  IF op='START' AND NOT COALESCE(NEW.status='IN_PROGRESS' AND NEW.actual_start_at=at_time
   AND ((OLD.status='SCHEDULED' AND OLD.actual_start_at IS NULL AND OLD.rank_season_id IS NULL)
    OR (OLD.status='IN_PROGRESS' AND OLD.actual_start_at=at_time AND OLD.rank_season_id IS NULL))
   AND NEW.tournament_team1_id IS NOT NULL AND NEW.tournament_team2_id IS NOT NULL AND NEW.court_id IS NOT NULL
   AND NEW.scheduled_start_at IS NOT NULL AND NEW.scheduled_end_at>NEW.scheduled_start_at
   AND ((OLD.status='SCHEDULED' AND NEW.rank_season_id IS NULL AND NEW.start_version IS NULL AND NEW.policy_id IS NULL)
    OR (NEW.rank_season_id=(SELECT season_id FROM tournament_match_commands WHERE command_id=cid)
     AND NEW.start_version>1 AND ((ranked_mode=1 AND BINARY NEW.policy_id='RANK_SEASON_MATCH_V1') OR (ranked_mode=0 AND BINARY NEW.policy_id='UNRANKED_SEASON_MATCH_V1')))),0)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 invalid Match START provenance'; END IF;
  IF op='RESULT' AND NOT EXISTS(SELECT 1 FROM tournament_match_commands c WHERE c.command_id=cid AND NEW.status='COMPLETED'
   AND ((OLD.status='IN_PROGRESS' AND OLD.result_recorded_at IS NULL AND OLD.rating_processed_at IS NULL)
    OR (OLD.status='COMPLETED' AND OLD.result_sequence IS NULL AND NEW.result_sequence IS NOT NULL
     AND OLD.result_recorded_at=c.occurred_at AND ((ranked_mode=1 AND OLD.rating_processed_at=c.occurred_at) OR (ranked_mode=0 AND OLD.rating_processed_at IS NULL))
     AND OLD.team1_score=c.home_score AND OLD.team2_score=c.away_score AND (OLD.winner_tournament_team_id <=> c.winner_entry_id))) AND NEW.actual_end_at=at_time AND NEW.actual_end_at>=OLD.actual_start_at
   AND NEW.result_recorded_at=at_time AND ((ranked_mode=1 AND NEW.rating_processed_at=at_time) OR (ranked_mode=0 AND NEW.rating_processed_at IS NULL AND NEW.result_sequence IS NULL AND BINARY NEW.policy_id='UNRANKED_SEASON_MATCH_V1')) AND NEW.result_recorded_by=c.actor_user_id
   AND NEW.team1_score=c.home_score AND NEW.team2_score=c.away_score AND (NEW.winner_tournament_team_id <=> c.winner_entry_id)
   AND NEW.rank_season_id=c.season_id AND (NEW.result_sequence IS NULL OR NEW.result_sequence>0)
   AND EXISTS(SELECT 1 FROM tournament_match_actual_players p WHERE p.command_id=cid AND p.side='TEAM1')
   AND EXISTS(SELECT 1 FROM tournament_match_actual_players p WHERE p.command_id=cid AND p.side='TEAM2'))
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 invalid complete result or actual players'; END IF;
  IF op='ASSIGN' AND NOT COALESCE(OLD.status IN ('CREATED','SCHEDULED') AND NEW.status=OLD.status
   AND (NEW.tournament_team1_id <=> OLD.tournament_team1_id OR (OLD.tournament_team1_id IS NULL AND EXISTS(SELECT 1 FROM tournament_match_progressions e WHERE e.assignment_command_id=cid AND e.slot='TEAM1' AND e.entry_id=NEW.tournament_team1_id)))
   AND (NEW.tournament_team2_id <=> OLD.tournament_team2_id OR (OLD.tournament_team2_id IS NULL AND EXISTS(SELECT 1 FROM tournament_match_progressions e WHERE e.assignment_command_id=cid AND e.slot='TEAM2' AND e.entry_id=NEW.tournament_team2_id)))
   AND (NOT (NEW.tournament_team1_id <=> OLD.tournament_team1_id) OR NOT (NEW.tournament_team2_id <=> OLD.tournament_team2_id)),0)
  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 invalid vacant slot assignment'; END IF;
 END IF;
END$$
CREATE TRIGGER tr_result_state_update BEFORE UPDATE ON tournament_match_states FOR EACH ROW
BEGIN
 IF NOT (NEW.match_id=OLD.match_id AND NEW.tournament_id=OLD.tournament_id AND NEW.fixture_number=OLD.fixture_number
  AND NEW.sport_id=OLD.sport_id AND NEW.season_id=OLD.season_id AND NEW.start_command_id=OLD.start_command_id AND NEW.generation_fingerprint=OLD.generation_fingerprint)
  OR NOT EXISTS(SELECT 1 FROM tournament_match_commands c JOIN matches m ON m.id=c.match_id
   WHERE c.command_id=NEW.last_command_id AND c.match_id=OLD.match_id AND c.expected_version=OLD.version AND c.resulting_version=NEW.version
   AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id=c.command_id)
   AND ((c.operation='SCHEDULE' AND m.status='SCHEDULED' AND m.court_id=c.court_id AND m.scheduled_start_at=c.scheduled_start_at AND m.scheduled_end_at=c.scheduled_end_at)
    OR (c.operation='START' AND m.status='IN_PROGRESS' AND m.actual_start_at=c.occurred_at AND m.rank_season_id=c.season_id AND m.start_version>1 AND (((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=1 AND BINARY m.policy_id='RANK_SEASON_MATCH_V1') OR ((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=0 AND BINARY m.policy_id='UNRANKED_SEASON_MATCH_V1')))
    OR (c.operation='RESULT' AND m.status='COMPLETED' AND m.team1_score=c.home_score AND m.team2_score=c.away_score AND (m.winner_tournament_team_id <=> c.winner_entry_id) AND m.result_recorded_at=c.occurred_at AND (((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=1 AND m.rating_processed_at=c.occurred_at AND m.result_sequence>0 AND BINARY m.policy_id='RANK_SEASON_MATCH_V1') OR ((SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=0 AND m.rating_processed_at IS NULL AND m.result_sequence IS NULL AND m.rank_season_id=c.season_id AND BINARY m.policy_id='UNRANKED_SEASON_MATCH_V1')))
    OR (c.operation='ASSIGN' AND m.status IN ('CREATED','SCHEDULED') AND (m.tournament_team1_id <=> c.team1_entry_id) AND (m.tournament_team2_id <=> c.team2_entry_id)
     AND EXISTS(SELECT 1 FROM tournament_match_progressions e WHERE e.assignment_command_id=c.command_id))))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 state cannot outrun actual lifecycle'; END IF;
END$$
CREATE TRIGGER tr_result_receipt_insert BEFORE INSERT ON tournament_match_receipts FOR EACH ROW
BEGIN
 DECLARE op VARCHAR(12); DECLARE ranked_mode BOOLEAN;
 SET ranked_mode=(SELECT t.is_ranked FROM tournaments t JOIN matches m ON m.tournament_id=t.id WHERE m.id=NEW.match_id);
 IF NOT EXISTS(SELECT 1 FROM tournament_match_states s JOIN tournament_match_commands c ON c.command_id=NEW.command_id
  WHERE s.match_id=NEW.match_id AND c.match_id=s.match_id AND s.version=c.resulting_version AND s.last_command_id=c.command_id)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 receipt requires finalized ordered state'; END IF;
 SELECT operation INTO op FROM tournament_match_commands WHERE command_id=NEW.command_id;
 IF op='RESULT' AND (
  NOT EXISTS(SELECT 1 FROM tournament_match_actual_players WHERE command_id=NEW.command_id AND side='TEAM1') OR
  NOT EXISTS(SELECT 1 FROM tournament_match_actual_players WHERE command_id=NEW.command_id AND side='TEAM2') OR
  (ranked_mode=1 AND (
  (SELECT COUNT(*) FROM tournament_match_actual_players WHERE command_id=NEW.command_id)<>(SELECT COUNT(*) FROM match_participants WHERE match_id=NEW.match_id) OR
  (SELECT COUNT(*) FROM tournament_match_actual_players WHERE command_id=NEW.command_id)<>(SELECT COUNT(*) FROM tournament_match_participant_links WHERE command_id=NEW.command_id) OR
  EXISTS(SELECT 1 FROM tournament_match_participant_links l JOIN match_participants p ON p.id=l.participant_id JOIN tournament_match_commands c ON c.command_id=l.command_id
   WHERE l.command_id=NEW.command_id AND (p.rating_before IS NULL OR p.rating_after IS NULL OR p.rating_after<>p.rating_before+p.rating_change
    OR p.rank_tier_before IS NULL OR p.rank_tier_after IS NULL OR p.result<>CASE WHEN c.home_score=c.away_score THEN 'DRAW' WHEN p.tournament_team_id=c.winner_entry_id THEN 'WIN' ELSE 'LOSS' END)))) OR
  (ranked_mode=0 AND (EXISTS(SELECT 1 FROM match_participants WHERE match_id=NEW.match_id) OR EXISTS(SELECT 1 FROM tournament_match_participant_links WHERE command_id=NEW.command_id))) OR
  EXISTS(SELECT 1 FROM tournament_match_progressions e WHERE e.source_result_command_id=NEW.command_id AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id=e.assignment_command_id)))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 incomplete settlement history or progression receipt'; END IF;
 IF NOT COALESCE(JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.commandId'))=NEW.command_id
  AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.matchId'))=CAST(NEW.match_id AS CHAR)
  AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.version'))=CAST((SELECT resulting_version FROM tournament_match_commands WHERE command_id=NEW.command_id) AS CHAR)
  AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.startCommandId'))=(SELECT start_command_id FROM tournament_match_commands WHERE command_id=NEW.command_id)
  AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.generationFingerprint'))=(SELECT generation_fingerprint FROM tournament_match_commands WHERE command_id=NEW.command_id)
  AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.protocol'))='TOURNAMENT_MATCH_V2'
  AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.fingerprint'))=(SELECT request_fingerprint FROM tournament_match_commands WHERE command_id=NEW.command_id),0)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 receipt identity mismatch'; END IF;
END$$
CREATE TRIGGER tr_result_participant_insert BEFORE INSERT ON match_participants FOR EACH ROW
BEGIN
 IF EXISTS(SELECT 1 FROM tournament_start_fixtures WHERE match_id=NEW.match_id) AND NOT EXISTS(
  SELECT 1 FROM tournament_match_commands c JOIN tournament_match_states s ON s.match_id=c.match_id AND s.version=c.expected_version
  JOIN tournament_match_actual_players p ON p.command_id=c.command_id AND p.user_id=NEW.user_id AND p.entry_id=NEW.tournament_team_id
  WHERE c.match_id=NEW.match_id AND c.operation='RESULT' AND (SELECT is_ranked FROM tournaments WHERE id=c.tournament_id)=1 AND NOT EXISTS(SELECT 1 FROM tournament_match_receipts r WHERE r.command_id=c.command_id)
  AND NEW.result=CASE WHEN c.home_score=c.away_score THEN 'DRAW' WHEN NEW.tournament_team_id=c.winner_entry_id THEN 'WIN' ELSE 'LOSS' END
  AND NEW.rating_before IS NOT NULL AND NEW.rating_after IS NOT NULL AND NEW.rating_after=NEW.rating_before+NEW.rating_change)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 history requires explicitly selected original player'; END IF;
END$$
CREATE TRIGGER tr_fair_play_report_insert BEFORE INSERT ON tournament_fair_play_reports FOR EACH ROW
BEGIN
 IF NOT EXISTS(SELECT 1 FROM tournament_match_states s JOIN matches m ON m.id=s.match_id
  JOIN tournament_starts t ON t.tournament_id=s.tournament_id AND t.command_id=s.start_command_id
  JOIN tournament_match_commands c ON c.command_id=s.last_command_id AND c.match_id=s.match_id AND c.operation='START'
  JOIN tournament_match_receipts r ON r.command_id=c.command_id AND r.match_id=m.id
  JOIN users u ON u.id=NEW.actor_user_id AND BINARY u.status='ACTIVE'
  JOIN user_roles ur ON ur.user_id=u.id JOIN role_permissions rp ON rp.role_id=ur.role_id
  JOIN permissions p ON p.id=rp.permission_id AND p.id=NEW.attesting_permission_id AND BINARY p.code='MANAGE_MATCHES'
  WHERE s.match_id=NEW.match_id AND s.tournament_id=NEW.tournament_id AND s.fixture_number=NEW.fixture_number
   AND s.sport_id=NEW.sport_id AND s.season_id=NEW.season_id AND s.start_command_id=NEW.start_command_id
   AND s.generation_fingerprint=NEW.generation_fingerprint AND s.version=NEW.expected_match_version
   AND t.capture_state='FROZEN' AND m.status='IN_PROGRESS' AND m.rank_season_id=NEW.season_id
   AND m.start_version>1 AND (((SELECT is_ranked FROM tournaments WHERE id=NEW.tournament_id)=1 AND BINARY m.policy_id='RANK_SEASON_MATCH_V1') OR ((SELECT is_ranked FROM tournaments WHERE id=NEW.tournament_id)=0 AND BINARY m.policy_id='UNRANKED_SEASON_MATCH_V1')) AND m.actual_start_at IS NOT NULL
   AND m.tournament_team1_id=NEW.team1_entry_id AND m.tournament_team2_id=NEW.team2_entry_id
   AND m.result_recorded_at IS NULL AND m.rating_processed_at IS NULL AND m.result_sequence IS NULL)
  OR EXISTS(SELECT 1 FROM tournament_match_commands WHERE command_id=NEW.command_id)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V11 attestation requires authorized original started Match'; END IF;
 -- Only the server assigns finalization time and hashes. HTTP actor authority remains the recorder's duty.
 SET NEW.finalized_at=UTC_TIMESTAMP(6);
 SET NEW.request_fingerprint=UPPER(SHA2(CONCAT('FAIR_PLAY_ATTEST_V1|',NEW.command_id,'|',NEW.tournament_id,'|',NEW.match_id,'|',NEW.fixture_number,'|',NEW.sport_id,'|',NEW.season_id,'|',NEW.start_command_id,'|',NEW.generation_fingerprint,'|',NEW.expected_match_version,'|',NEW.team1_entry_id,'|',NEW.team2_entry_id,'|',NEW.home_fair_play,'|',NEW.away_fair_play,'|',NEW.actor_user_id,'|',NEW.attesting_permission_id,'|',NEW.policy_version),256));
 SET NEW.audit_fingerprint=UPPER(SHA2(CONCAT('FAIR_PLAY_AUDIT_V1|',NEW.command_id,'|',NEW.request_fingerprint,'|',DATE_FORMAT(NEW.finalized_at,'%Y-%m-%dT%H:%i:%s.%fZ')),256));
END$$
CREATE TRIGGER tr_unranked_mode_guard BEFORE UPDATE ON tournaments FOR EACH ROW FOLLOWS tr_start_tournament_status
BEGIN
 IF NOT (NEW.is_ranked <=> OLD.is_ranked) AND EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=OLD.id)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V12 immutable START rank mode'; END IF;
END$$
DELIMITER ;
