package com.sporthub.domain.tournament;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SeasonRegistrationProtocolTest {
    static final String ID = "20d08858-a0a9-4d8c-bd0c-8beecf88fa4a";

    Command command(List<Long> ids) {
        return new Command(ID, "SUBMIT", 1, 2, 0, ids, null);
    }

    @Test
    void canonicalIdentityAndSeparateVersionedDigest() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Command(ID.toUpperCase(), "SUBMIT", 1, 2, 0, List.of(7L), null));
        var digest = command(List.of(7L)).fingerprint(3, 1, 4, 5);
        assertTrue(digest.matches("[0-9A-F]{64}"));
        assertEquals(digest, command(List.of(7L)).fingerprint(3, 1, 4, 5));
        assertNotEquals(digest, command(List.of(7L)).fingerprint(8, 1, 4, 5));
    }

    @Test
    void nominationOrderingDeterministicAndImmutable() {
        var a = command(List.of(8L, 7L));
        assertEquals(a.fingerprint(3, 1, 4, 5), command(List.of(7L, 8L)).fingerprint(3, 1, 4, 5));
        assertThrows(UnsupportedOperationException.class, () -> a.memberUserIds().clear());
    }

    @Test
    void reviewCannotChooseAnotherTeamOrNominate() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Command(ID, "APPROVE", 1, 2, 1, List.of(), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Command(ID, "APPROVE", 1, 0, 1, List.of(7L), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Command(ID, "REJECT", 1, 0, 1, List.of(), " "));
    }

    @Test
    void lengthEncodingAvoidsConcatenationCollisions() {
        assertNotEquals(
                SeasonRegistrationProtocol.digest(List.of("ab", "c")),
                SeasonRegistrationProtocol.digest(List.of("a", "bc")));
        assertNotEquals(
                SeasonRegistrationProtocol.digest(List.of("?", "x")),
                SeasonRegistrationProtocol.digest(List.of("e", "x")));
    }

    @Test
    void bigIdsSerializeAsStrings() throws Exception {
        var row =
                new SeasonRegistrationPolicy.FrozenPlayer(
                        9007199254740993L, 4, 1, false, null, null, null, null);
        var data = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(row));
        assertEquals("9007199254740993", data.get("userId").textValue());
        assertTrue(data.get("rankId").isNull());
    }
}
