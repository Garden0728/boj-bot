package dev.bojbot.collect;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class CheckPolicyTest {

    private final CheckPolicy policy = new CheckPolicy(Duration.ofSeconds(10), Duration.ofSeconds(40), Duration.ofMinutes(30));
    private final Instant now = Instant.parse("2026-12-22T12:00:00Z");

    @Test
    void 최근_30분_안에_푼_사람은_10초마다() {
        assertThat(policy.interval(now.minusSeconds(60), now)).isEqualTo(Duration.ofSeconds(10));
        assertThat(policy.interval(now.minus(Duration.ofMinutes(29)), now)).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void 오래_조용했거나_푼_적_없으면_40초마다() {
        assertThat(policy.interval(now.minus(Duration.ofMinutes(30)), now)).isEqualTo(Duration.ofSeconds(40));
        assertThat(policy.interval(null, now)).isEqualTo(Duration.ofSeconds(40));
    }
}
