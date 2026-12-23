package dev.bojbot.solvedac.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.time.OffsetDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ActivityEvent(long id, String type, String occurredAt, Problem problem) {

    public static final String TYPE_SOLVED = "solved";

    public boolean isSolved() {
        return TYPE_SOLVED.equals(type) && problem != null;
    }

    public Instant occurredAtInstant() {
        return OffsetDateTime.parse(occurredAt).toInstant();
    }
}
