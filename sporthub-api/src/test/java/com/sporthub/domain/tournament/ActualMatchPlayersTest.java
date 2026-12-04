package com.sporthub.domain.tournament;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActualMatchPlayersTest {
    @Test
    void explicitSubsetDoesNotInferBenchPlayers() {
        var chosen =
                ActualMatchPlayers.select(
                        List.of(1L), List.of(3L), List.of(1L, 2L), List.of(3L, 4L), 1, 2);
        assertEquals(Set.of(1L, 3L), chosen.all());
        assertThrows(UnsupportedOperationException.class, () -> chosen.first().add(2L));
    }

    @Test
    void duplicatesMissingForeignAndCrossSideReject() {
        for (var ids : List.of(List.<Long>of(), List.of(1L, 1L), List.of(3L), List.of(-1L)))
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            ActualMatchPlayers.select(
                                    ids, List.of(3L), List.of(1L, 2L), List.of(3L, 4L), 1, 2));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ActualMatchPlayers.select(
                                Arrays.asList((Long) null),
                                List.of(3L),
                                List.of(1L),
                                List.of(3L),
                                1,
                                2));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ActualMatchPlayers.select(
                                List.of(1L), List.of(1L), List.of(1L), List.of(1L), 1, 2));
    }

    @Test
    void invalidFrozenInventoryAndCountLimitsReject() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ActualMatchPlayers.select(
                                List.of(1L), List.of(3L), List.of(1L, 1L), List.of(3L), 1, 2));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ActualMatchPlayers.select(
                                List.of(1L), List.of(3L), List.of(1L, 2L), List.of(3L, 4L), 2, 2));
    }
}
