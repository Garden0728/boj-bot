package dev.bojbot.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 대시보드 실시간 탭이 한 번에 받는 값. */
public record DashboardSnapshot(
        Instant generatedAt,
        Health health,
        Latency latency,
        Outbox outbox,
        SolvedAc solvedAc,
        Collector collector
) {

    public enum SolvedAcState { UP, LIMITED, DOWN, UNKNOWN }

    public record Health(boolean server, boolean database, boolean redis, SolvedAcState solvedAc,
                         boolean notifier, String notifierError) {
    }

    /**
     * endToEnd: 풀이 시각(occurredAt) → 전송. afterDetect: 우리가 발견한 시각 → 전송.
     * 데모에서는 가짜 solved.ac가 풀이를 바로 보여주므로 endToEnd가 곧 "우리 구간"이다.
     */
    public record Latency(int windowMinutes, long sloMs, int count,
                          Long endToEndP50Ms, Long endToEndP99Ms,
                          Long afterDetectP50Ms, Long afterDetectP99Ms,
                          List<LatencyPoint> series) {
    }

    public record LatencyPoint(Instant at, int count, Long endToEndP99Ms, Long afterDetectP99Ms) {
    }

    public record Outbox(long pending, long sending, long sent, Long oldestUnsentAgeMs) {
    }

    public record SolvedAc(long rateLimit, long rateRemaining, Map<String, Integer> lastMinute, Instant lastCallAt) {
    }

    public record Collector(Integer members, Integer checked, Integer failed, Integer saved, Boolean rateLimited,
                            Instant lastRoundAt) {
    }
}
