package com.sporthub.dto.request;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import java.util.*;

@JsonDeserialize(using = RankedRegistrationCommandRequest.Reader.class)
public record RankedRegistrationCommandRequest(
        String commandId, long teamId, List<Long> memberUserIds) {
    public RankedRegistrationCommandRequest {
        if (commandId == null
                || !commandId.matches(
                        "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
                || teamId <= 0
                || memberUserIds == null
                || memberUserIds.isEmpty()
                || memberUserIds.stream().anyMatch(v -> v == null || v <= 0)
                || new HashSet<>(memberUserIds).size() != memberUserIds.size()) throw invalid();
        memberUserIds = memberUserIds.stream().sorted().toList();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("INVALID_TOURNAMENT_REGISTRATION_COMMAND");
    }

    public static final class Reader extends JsonDeserializer<RankedRegistrationCommandRequest> {
        @Override
        public RankedRegistrationCommandRequest deserialize(
                JsonParser p, DeserializationContext context) throws IOException {
            if (p.currentToken() != JsonToken.START_OBJECT) throw bad(p);
            String command = null;
            long team = 0;
            List<Long> members = null;
            Set<String> seen = new HashSet<>();
            while (p.nextToken() != JsonToken.END_OBJECT) {
                if (p.currentToken() != JsonToken.FIELD_NAME) throw bad(p);
                String field = p.currentName();
                if (!seen.add(field)) throw bad(p);
                p.nextToken();
                switch (field) {
                    case "commandId" -> {
                        if (p.currentToken() != JsonToken.VALUE_STRING) throw bad(p);
                        command = p.getText();
                    }
                    case "teamId" -> team = integer(p);
                    case "memberUserIds" -> {
                        if (p.currentToken() != JsonToken.START_ARRAY) throw bad(p);
                        members = new ArrayList<>();
                        while (p.nextToken() != JsonToken.END_ARRAY) members.add(integer(p));
                    }
                    default -> throw bad(p);
                }
            }
            if (seen.size() != 3) throw bad(p);
            try {
                return new RankedRegistrationCommandRequest(command, team, members);
            } catch (IllegalArgumentException failure) {
                throw bad(p);
            }
        }

        private static long integer(JsonParser p) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) throw bad(p);
            try {
                long value = p.getLongValue();
                if (value <= 0) throw bad(p);
                return value;
            } catch (com.fasterxml.jackson.core.exc.InputCoercionException overflow) {
                throw bad(p);
            }
        }

        private static JsonMappingException bad(JsonParser p) {
            return JsonMappingException.from(p, "INVALID_TOURNAMENT_REGISTRATION_COMMAND");
        }
    }
}
