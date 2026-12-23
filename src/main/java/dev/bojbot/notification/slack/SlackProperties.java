package dev.bojbot.notification.slack;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("slack")
public record SlackProperties(String baseUrl, String botToken, String channelId, Duration timeout) {

    public SlackProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://slack.com/api";
        }
        if (timeout == null) {
            timeout = Duration.ofSeconds(3);
        }
    }

    public boolean configured() {
        return botToken != null && !botToken.isBlank() && channelId != null && !channelId.isBlank();
    }
}
