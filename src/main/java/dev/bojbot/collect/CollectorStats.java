package dev.bojbot.collect;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** 마지막 수집 바퀴의 결과. 대시보드가 본다. */
@Component
public class CollectorStats {

    private final Clock clock;
    private volatile FixedIntervalCollector.RoundResult lastRound;
    private volatile Instant lastRoundAt;

    public CollectorStats(Clock clock) {
        this.clock = clock;
    }

    public void recordRound(FixedIntervalCollector.RoundResult result) {
        lastRound = result;
        lastRoundAt = clock.instant();
    }

    public FixedIntervalCollector.RoundResult lastRound() {
        return lastRound;
    }

    public Instant lastRoundAt() {
        return lastRoundAt;
    }
}
