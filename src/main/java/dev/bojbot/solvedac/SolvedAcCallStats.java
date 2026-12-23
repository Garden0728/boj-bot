package dev.bojbot.solvedac;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.springframework.stereotype.Component;

/** 최근 1분 동안 solved.ac 호출 결과를 종류별로 센다. 대시보드가 본다. */
@Component
public class SolvedAcCallStats {

    public enum Outcome { OK, RATE_LIMITED, SERVER_ERROR, NOT_FOUND, REJECTED }

    static final Duration WINDOW = Duration.ofMinutes(1);

    private final Clock clock;
    private final Map<Outcome, ConcurrentLinkedDeque<Instant>> calls = new EnumMap<>(Outcome.class);
    private volatile Outcome lastOutcome;
    private volatile Instant lastCallAt;

    public SolvedAcCallStats(Clock clock) {
        this.clock = clock;
        for (Outcome outcome : Outcome.values()) {
            calls.put(outcome, new ConcurrentLinkedDeque<>());
        }
    }

    public void record(Outcome outcome) {
        Instant now = clock.instant();
        calls.get(outcome).addLast(now);
        lastOutcome = outcome;
        lastCallAt = now;
    }

    public Map<Outcome, Integer> lastMinute() {
        Instant cutoff = clock.instant().minus(WINDOW);
        Map<Outcome, Integer> counts = new EnumMap<>(Outcome.class);
        calls.forEach((outcome, deque) -> {
            while (!deque.isEmpty() && deque.peekFirst().isBefore(cutoff)) {
                deque.pollFirst();
            }
            counts.put(outcome, deque.size());
        });
        return counts;
    }

    public Outcome lastOutcome() {
        return lastOutcome;
    }

    public Instant lastCallAt() {
        return lastCallAt;
    }
}
