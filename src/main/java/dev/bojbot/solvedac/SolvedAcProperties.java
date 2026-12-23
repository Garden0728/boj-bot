package dev.bojbot.solvedac;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("solvedac")
public record SolvedAcProperties(
        String baseUrl,
        String clientId,
        String clientSecret,
        Duration connectTimeout,
        Duration readTimeout
) {
}
