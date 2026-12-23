package dev.bojbot.dashboard;

import dev.bojbot.collect.CollectorStats;
import dev.bojbot.collect.FixedIntervalCollector;
import dev.bojbot.notification.NotifierHealth;
import dev.bojbot.notification.data.entity.OutboxMessage;
import dev.bojbot.notification.data.entity.OutboxStatus;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solvedac.RateLimitState;
import dev.bojbot.solvedac.SolvedAcCallStats;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DashboardService {

    static final Duration WINDOW = Duration.ofMinutes(10);
    static final Duration BUCKET = Duration.ofSeconds(30);
    static final long SLO_MS = 60_000;

    private final OutboxMessageRepository outboxMessageRepository;
    private final RateLimitState rateLimitState;
    private final SolvedAcCallStats callStats;
    private final CollectorStats collectorStats;
    private final NotifierHealth notifierHealth;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    public DashboardSnapshot snapshot() {
        Instant now = clock.instant();
        boolean database = check(() -> jdbcTemplate.queryForObject("SELECT 1", Integer.class));
        boolean redis = check(() -> redisTemplate.execute((org.springframework.data.redis.core.RedisCallback<String>)
                connection -> connection.ping()));
        DashboardSnapshot.Health health = new DashboardSnapshot.Health(true, database, redis, solvedAcState(),
                notifierHealth.healthy(), notifierHealth.healthy() ? null : notifierHealth.lastError());
        return new DashboardSnapshot(now, health,
                database ? latency(now) : emptyLatency(),
                database ? outbox(now) : new DashboardSnapshot.Outbox(-1, -1, -1, null),
                solvedAc(), collector());
    }

    private DashboardSnapshot.SolvedAcState solvedAcState() {
        SolvedAcCallStats.Outcome last = callStats.lastOutcome();
        if (last == null) {
            return DashboardSnapshot.SolvedAcState.UNKNOWN;
        }
        return switch (last) {
            case OK, NOT_FOUND -> DashboardSnapshot.SolvedAcState.UP;
            case RATE_LIMITED -> DashboardSnapshot.SolvedAcState.LIMITED;
            case SERVER_ERROR, REJECTED -> DashboardSnapshot.SolvedAcState.DOWN;
        };
    }

    private DashboardSnapshot.Latency latency(Instant now) {
        List<OutboxMessage> sent = outboxMessageRepository.findBySentAtAfter(now.minus(WINDOW));
        List<DashboardSnapshot.LatencyPoint> series = new ArrayList<>();
        Instant start = now.minus(WINDOW);
        for (Instant bucketStart = start; bucketStart.isBefore(now); bucketStart = bucketStart.plus(BUCKET)) {
            Instant from = bucketStart;
            Instant to = bucketStart.plus(BUCKET);
            List<OutboxMessage> inBucket = sent.stream()
                    .filter(m -> !m.getSentAt().isBefore(from) && m.getSentAt().isBefore(to))
                    .toList();
            series.add(new DashboardSnapshot.LatencyPoint(to, inBucket.size(),
                    percentile(inBucket, this::endToEndMs, 0.99), percentile(inBucket, this::afterDetectMs, 0.99)));
        }
        return new DashboardSnapshot.Latency((int) WINDOW.toMinutes(), SLO_MS, sent.size(),
                percentile(sent, this::endToEndMs, 0.50), percentile(sent, this::endToEndMs, 0.99),
                percentile(sent, this::afterDetectMs, 0.50), percentile(sent, this::afterDetectMs, 0.99),
                series);
    }

    private DashboardSnapshot.Latency emptyLatency() {
        return new DashboardSnapshot.Latency((int) WINDOW.toMinutes(), SLO_MS, 0, null, null, null, null, List.of());
    }

    private Long endToEndMs(OutboxMessage m) {
        return m.getOccurredAt() == null ? null : Duration.between(m.getOccurredAt(), m.getSentAt()).toMillis();
    }

    private Long afterDetectMs(OutboxMessage m) {
        return Duration.between(m.getCreatedAt(), m.getSentAt()).toMillis();
    }

    /** 가장 가까운 순위 방식의 백분위수. 값이 없으면 null. */
    static Long percentile(List<OutboxMessage> messages, Function<OutboxMessage, Long> metric, double p) {
        List<Long> values = messages.stream().map(metric).filter(v -> v != null).sorted().toList();
        if (values.isEmpty()) {
            return null;
        }
        int rank = (int) Math.ceil(p * values.size());
        return values.get(Math.max(0, rank - 1));
    }

    private DashboardSnapshot.Outbox outbox(Instant now) {
        Long oldestAge = outboxMessageRepository
                .findFirstByStatusInOrderByIdAsc(EnumSet.of(OutboxStatus.PENDING, OutboxStatus.SENDING))
                .map(m -> Duration.between(m.getCreatedAt(), now).toMillis())
                .orElse(null);
        return new DashboardSnapshot.Outbox(
                outboxMessageRepository.countByStatus(OutboxStatus.PENDING),
                outboxMessageRepository.countByStatus(OutboxStatus.SENDING),
                outboxMessageRepository.countByStatus(OutboxStatus.SENT),
                oldestAge);
    }

    private DashboardSnapshot.SolvedAc solvedAc() {
        Map<String, Integer> lastMinute = new LinkedHashMap<>();
        callStats.lastMinute().forEach((outcome, count) -> lastMinute.put(outcome.name(), count));
        return new DashboardSnapshot.SolvedAc(rateLimitState.limit(), rateLimitState.remaining(), lastMinute,
                callStats.lastCallAt());
    }

    private DashboardSnapshot.Collector collector() {
        FixedIntervalCollector.RoundResult round = collectorStats.lastRound();
        if (round == null) {
            return new DashboardSnapshot.Collector(null, null, null, null, null, null);
        }
        return new DashboardSnapshot.Collector(round.members(), round.checked(), round.failed(), round.saved(),
                round.rateLimited(), collectorStats.lastRoundAt());
    }

    private static boolean check(Runnable probe) {
        try {
            probe.run();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
