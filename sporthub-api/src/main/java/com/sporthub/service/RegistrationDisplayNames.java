package com.sporthub.service;

import com.sporthubrank.persistence.RegistrationWorkflowV2;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class RegistrationDisplayNames {
    private final NamedParameterJdbcTemplate jdbc;

    public RegistrationDisplayNames(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    public Inventory enrich(RegistrationWorkflowV2.Inventory inventory) {
        var teamIds =
                inventory.content().stream()
                        .map(RegistrationWorkflowV2.Entry::teamId)
                        .distinct()
                        .toList();
        var userIds = new HashSet<String>();
        for (var entry : inventory.content()) {
            userIds.addAll(entry.nominatedUserIds());
            entry.frozenPlayers().forEach(p -> userIds.add(Long.toString(p.userId())));
        }
        Map<String, String> teams = new HashMap<>();
        Map<String, Person> people = new HashMap<>();
        if (!teamIds.isEmpty())
            jdbc.query(
                    "SELECT id,name FROM teams WHERE id IN (:ids)",
                    Map.of("ids", teamIds),
                    r -> {
                        teams.put(r.getString(1), r.getString(2));
                    });
        if (!userIds.isEmpty())
            jdbc.query(
                    """
                    SELECT u.id, COALESCE(NULLIF(TRIM(p.full_name), ''), u.username) AS name,
                           u.username, u.email, p.avatar_url, r.rank_tier, r.rating_points
                    FROM users u
                    LEFT JOIN user_profiles p ON p.user_id = u.id
                    LEFT JOIN user_sport_ranks r ON r.user_id = u.id AND r.sport_id =
                        (SELECT sport_id FROM tournaments WHERE id = :tournament)
                    WHERE u.id IN (:ids)
                    """,
                    Map.of("ids", userIds, "tournament", inventory.tournamentId()),
                    r -> {
                        var id = r.getString("id");
                        people.put(id, new Person(
                                id, r.getString("name"), r.getString("username"),
                                r.getString("email"), r.getString("avatar_url"),
                                r.getString("rank_tier"), r.getObject("rating_points", Integer.class)));
                    });
        return new Inventory(
                inventory,
                inventory.content().stream()
                        .map(
                                e ->
                                        new Entry(
                                                e,
                                                teams.get(e.teamId()),
                                                e.nominatedUserIds().stream()
                                                        .map(id -> people.getOrDefault(id,
                                                                new Person(id, null, null, null, null, null, null)))
                                                        .toList(),
                                                e.frozenPlayers().stream()
                                                        .map(p -> {
                                                            var person = people.get(Long.toString(p.userId()));
                                                            return new Frozen(p, person == null ? null : person.fullName());
                                                        })
                                                        .toList()))
                        .toList());
    }

    public ApprovalPreview enrichPreview(RegistrationWorkflowV2.ApprovalPreview preview) {
        var userIds = preview.proposedPlayers().stream().map(FrozenPlayer::userId).toList();
        Map<Long, String> avatars = new HashMap<>();
        if (!userIds.isEmpty())
            jdbc.query(
                    "SELECT user_id, avatar_url FROM user_profiles WHERE user_id IN (:ids)",
                    Map.of("ids", userIds),
                    r -> {
                        avatars.put(r.getLong(1), r.getString(2));
                    });
        return new ApprovalPreview(
                preview,
                preview.proposedPlayers().stream()
                        .map(player -> new PreviewPlayer(player, avatars.get(player.userId())))
                        .toList());
    }

    public record ApprovalPreview(
            @JsonUnwrapped @JsonIgnoreProperties("proposedPlayers")
                    RegistrationWorkflowV2.ApprovalPreview preview,
            List<PreviewPlayer> proposedPlayers) {}

    public record PreviewPlayer(@JsonUnwrapped FrozenPlayer player, String avatarUrl) {}

    public record Person(
            String userId, String fullName, String username, String email, String avatarUrl,
            String currentRankTier, Integer currentElo) {}

    public record Frozen(
            @JsonUnwrapped
                    com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer player,
            String fullName) {}

    public record Entry(
            @JsonUnwrapped @com.fasterxml.jackson.annotation.JsonIgnoreProperties("frozenPlayers")
                    RegistrationWorkflowV2.Entry entry,
            String teamName,
            List<Person> nominatedPlayers,
            List<Frozen> frozenPlayers) {}

    public record Inventory(
            @JsonUnwrapped @com.fasterxml.jackson.annotation.JsonIgnoreProperties("content")
                    RegistrationWorkflowV2.Inventory inventory,
            List<Entry> content) {}
}
