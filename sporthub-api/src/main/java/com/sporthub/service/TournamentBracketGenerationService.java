package com.sporthub.service;

import com.sporthub.dto.request.MatchCreationRequest;
import com.sporthub.dto.request.TournamentWriteRequest.Options;
import com.sporthub.entity.Tournament;
import com.sporthub.entity.TournamentRound;
import com.sporthub.repository.TournamentRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TournamentBracketGenerationService {
    private final TournamentRepository tournaments;
    private final TournamentQueryService queries;
    private final MatchLifecycleService matches;
    private final TournamentKnockoutService knockout;
    private final JdbcTemplate jdbc;
    private final EntityManager entities;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean generate(long id) {
        Tournament tournament = tournaments.findForUpdate(id).orElse(null);
        if (tournament == null
                || !"REGISTRATION_CLOSED".equals(tournament.getStatus())
                || !"SINGLE_ELIMINATION".equals(tournament.getBracketType())) {
            return false;
        }
        if (jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tournament_rounds WHERE tournament_id = ?",
                        Long.class,
                        id)
                > 0) {
            return false;
        }
        List<Long> teams =
                jdbc.queryForList(
                        """
            SELECT id FROM tournament_teams
            WHERE tournament_id = ? AND registration_status = 'APPROVED'
            ORDER BY CASE WHEN seed_number IS NULL THEN 1 ELSE 0 END, seed_number, id
            """,
                        Long.class,
                        id);
        if (!TournamentManagementService.supports(teams.size())
                || tournament.getMaxTeams() == null
                || teams.size() > tournament.getMaxTeams()) {
            return false;
        }

        Options options = queries.readOptions(tournament.getFormatOptions());
        if (options == null) {
            options = Options.DEFAULT;
        }
        if (teams.size() == 4 && options.fourTeams() == 1) {
            knockout.build(
                    tournament,
                    0,
                    List.of(teams.get(0), teams.get(3), teams.get(1), teams.get(2)),
                    true);
        } else {
            generateGroups(tournament, teams, options);
        }
        return true;
    }

    private void generateGroups(Tournament tournament, List<Long> teams, Options options) {
        int size = teams.size();
        int groupCount;
        if (size <= 5) {
            groupCount = 1;
        } else if (size <= 8) {
            groupCount = 2;
        } else if (size == 12 && options.twelveTeams() == 1) {
            groupCount = 4;
        } else {
            groupCount = size <= 12 ? 3 : size / 4;
        }

        List<List<Long>> groups = new ArrayList<>();
        for (int index = 0; index < groupCount; index++) {
            groups.add(new ArrayList<>());
        }
        for (int index = 0; index < size; index++) {
            int group = index % groupCount;
            if (index / groupCount % 2 != 0) {
                group = groupCount - 1 - group;
            }
            groups.get(group).add(teams.get(index));
        }

        List<Long> lots = new ArrayList<>(teams);
        Collections.shuffle(lots);
        for (int index = 0; index < lots.size(); index++) {
            jdbc.update(
                    "UPDATE tournament_teams SET draw_lot = ? WHERE id = ?",
                    index,
                    lots.get(index));
        }

        int matchNumber = 1;
        for (int index = 0; index < groupCount; index++) {
            String name = "Group " + (char) ('A' + index);
            var round = new TournamentRound();
            round.setTournament(tournament);
            round.setRoundNumber(index + 1);
            round.setName(name);
            round.setGroupName(name);
            entities.persist(round);

            List<Long> rotation = groups.get(index);
            if (rotation.size() % 2 != 0) {
                rotation.add(null);
            }
            for (int turn = 1; turn < rotation.size(); turn++) {
                for (int position = 0; position < rotation.size() / 2; position++) {
                    Long home = rotation.get(position);
                    Long away = rotation.get(rotation.size() - 1 - position);
                    if (home != null && away != null) {
                        matches.create(
                                new MatchCreationRequest(
                                        tournament.getId(),
                                        round.getId(),
                                        matchNumber++,
                                        home,
                                        away,
                                        null,
                                        null));
                    }
                }
                rotation.add(1, rotation.removeLast());
            }
        }
    }
}
