package com.sporthub.service;

import com.sporthubrank.persistence.RegistrationWorkflowV2;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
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
        Map<String, String> teams = new HashMap<>(), people = new HashMap<>();
        if (!teamIds.isEmpty())
            jdbc.query(
                    "SELECT id,name FROM teams WHERE id IN (:ids)",
                    Map.of("ids", teamIds),
                    r -> {
                        teams.put(r.getString(1), r.getString(2));
                    });
        if (!userIds.isEmpty())
            jdbc.query(
                    "SELECT u.id,COALESCE(NULLIF(TRIM(p.full_name),''),u.username) AS name FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id WHERE u.id IN (:ids)",
                    Map.of("ids", userIds),
                    r -> {
                        people.put(r.getString(1), r.getString(2));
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
                                                        .map(id -> new Person(id, people.get(id)))
                                                        .toList(),
                                                e.frozenPlayers().stream()
                                                        .map(
                                                                p ->
                                                                        new Frozen(
                                                                                p,
                                                                                people.get(
                                                                                        Long
                                                                                                .toString(
                                                                                                        p
                                                                                                                .userId()))))
                                                        .toList()))
                        .toList());
    }

    public record Person(String userId, String fullName) {}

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
