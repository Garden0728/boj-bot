package dev.bojbot.solvedac.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProblemTitle(String language, String title, boolean isOriginal) {
}
