package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SeasonMysqlScriptTest {
    @Test void semicolonsInDataAndProcedureBodiesAreNotStatementBoundaries() {
        var parts=SeasonMysqlScript.statements("INSERT INTO t VALUES('a; b', 'quote\\\'s');\nDELIMITER $$\nCREATE PROCEDURE p() BEGIN SELECT 'x; y'; END$$\nDELIMITER ;\nCALL p();\n");
        assertEquals(3,parts.size());assertTrue(parts.get(0).contains("a; b"));assertTrue(parts.get(1).endsWith("END"));
    }
    @Test void unfinishedQuoteOrBodyIsRejected() {assertThrows(IllegalArgumentException.class,()->SeasonMysqlScript.statements("INSERT INTO t VALUES('oops);"));}
}
