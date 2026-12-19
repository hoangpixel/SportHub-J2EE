package com.sporthub.dto.request;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import java.util.HashSet;

@JsonDeserialize(using = RankedRegistrationApprovalRequest.Reader.class)
public record RankedRegistrationApprovalRequest(String commandId, long expectedVersion) {
    public RankedRegistrationApprovalRequest {
        if (!canonicalUuid(commandId) || expectedVersion <= 0)
            throw new IllegalArgumentException("INVALID_TOURNAMENT_REGISTRATION_COMMAND");
    }

    public static boolean canonicalUuid(String value) {
        return value != null
                && value.matches(
                        "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    }

    public static final class Reader extends JsonDeserializer<RankedRegistrationApprovalRequest> {
        @Override
        public RankedRegistrationApprovalRequest deserialize(
                JsonParser p, DeserializationContext context) throws IOException {
            if (p.currentToken() != JsonToken.START_OBJECT) throw bad(p);
            String command = null;
            long version = 0;
            var seen = new HashSet<String>();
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
                    case "expectedVersion" -> {
                        if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) throw bad(p);
                        try {
                            version = p.getLongValue();
                        } catch (com.fasterxml.jackson.core.exc.InputCoercionException overflow) {
                            throw bad(p);
                        }
                    }
                    default -> throw bad(p);
                }
            }
            if (seen.size() != 2) throw bad(p);
            try {
                return new RankedRegistrationApprovalRequest(command, version);
            } catch (IllegalArgumentException invalid) {
                throw bad(p);
            }
        }

        private static JsonMappingException bad(JsonParser p) {
            return JsonMappingException.from(p, "INVALID_TOURNAMENT_REGISTRATION_COMMAND");
        }
    }
}
