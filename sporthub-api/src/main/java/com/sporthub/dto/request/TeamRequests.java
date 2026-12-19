package com.sporthub.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.net.URI;

public final class TeamRequests {
    private TeamRequests() {}

    public record Create(Long sportId, String name, String description, String logoUrl) {
        public Create {
            if (sportId == null || sportId <= 0) throw invalid();
            validate(name, description, logoUrl);
        }

        @JsonAnySetter
        public void unknown(String field, Object value) {
            throw invalid();
        }
    }

    public record Update(String name, String description, String logoUrl) {
        public Update {
            validate(name, description, logoUrl);
        }

        @JsonAnySetter
        public void unknown(String field, Object value) {
            throw invalid();
        }
    }

    private static void validate(String name, String description, String logo) {
        if (name == null
                || name.isBlank()
                || name.codePointCount(0, name.length()) > 150
                || description != null && description.codePointCount(0, description.length()) > 4000
                || logo != null && logo.length() > 500) throw invalid();
        if (logo != null) {
            try {
                var uri = URI.create(logo);
                if (!"https".equalsIgnoreCase(uri.getScheme())
                        || uri.getHost() == null
                        || uri.getRawUserInfo() != null) throw invalid();
            } catch (IllegalArgumentException failure) {
                throw invalid();
            }
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("INVALID_TEAM_METADATA");
    }
}
