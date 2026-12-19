package com.sporthubrank.persistence;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;

public final class RankPersistenceException extends RuntimeException {
    public enum Kind {
        DUPLICATE_KEY,
        DEADLOCK,
        LOCK_TIMEOUT,
        CONSTRAINT,
        MISSING_SCHEMA,
        OTHER
    }

    private final Kind kind;

    public RankPersistenceException(Kind kind, RuntimeException cause) {
        super("Rank persistence failed: " + kind, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public static Kind classify(Throwable failure) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        var pending = new ArrayDeque<Throwable>();
        pending.add(failure);
        while (!pending.isEmpty()) {
            Throwable current = pending.removeFirst();
            if (!seen.add(current)) continue;
            if (current instanceof SQLException sql) {
                Kind identified =
                        switch (sql.getErrorCode()) {
                            case 1062 -> Kind.DUPLICATE_KEY;
                            case 1213 -> Kind.DEADLOCK;
                            case 1205 -> Kind.LOCK_TIMEOUT;
                            case 1451, 1452, 3819, 1644 -> Kind.CONSTRAINT;
                            case 1146, 1054 -> Kind.MISSING_SCHEMA;
                            default -> Kind.OTHER;
                        };
                if (identified != Kind.OTHER) return identified;
                if (sql.getNextException() != null) pending.addLast(sql.getNextException());
            }
            if (current.getCause() != null) pending.addLast(current.getCause());
        }
        return Kind.OTHER;
    }
}
