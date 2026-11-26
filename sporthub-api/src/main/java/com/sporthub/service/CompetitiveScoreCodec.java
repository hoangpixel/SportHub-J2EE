package com.sporthub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.dto.response.CompetitiveMatchScore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CompetitiveScoreCodec {
    private final ObjectMapper json;

    public CompetitiveMatchScore read(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return json.readValue(raw, CompetitiveMatchScore.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid stored competitive score.", exception);
        }
    }

    public String write(CompetitiveMatchScore score) {
        if (score == null) {
            return null;
        }
        try {
            return json.writeValueAsString(score);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not store competitive score.", exception);
        }
    }
}
