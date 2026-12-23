package dev.bojbot.collect;

import dev.bojbot.solvedac.RateLimitState;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/**
 * 앱 공유 버킷(사용자 토큰 없는 요청, 600개 초당 2개 충전)을 우리 쪽에서 미리 아낀다.
 * 서버 응답을 기다렸다가 429를 맞는 대신, 초당 1.8개(여유 10%)만 쓰고, 남은 한도 헤더가 10 아래면 멈춘다.
 * 429를 받으면 Retry-After 동안 쉰다.
 */
@Component
public class AppBucketLimiter {

    static final double REFILL_PER_SECOND = 1.8;
    static final double CAPACITY = 60;
    static final long LOW_WATERMARK = 10;

    private final Clock clock;
    private final RateLimitState rateLimitState;
    private double tokens = CAPACITY;
    private Instant last;
    private Instant pausedUntil = Instant.EPOCH;

    public AppBucketLimiter(Clock clock, RateLimitState rateLimitState) {
        this.clock = clock;
        this.rateLimitState = rateLimitState;
        this.last = clock.instant();
    }

    public synchronized boolean tryAcquire() {
        Instant now = clock.instant();
        if (now.isBefore(pausedUntil)) {
            return false;
        }
        long remaining = rateLimitState.remaining();
        if (remaining >= 0 && remaining < LOW_WATERMARK) {
            return false;
        }
        tokens = Math.min(CAPACITY, tokens + Duration.between(last, now).toMillis() / 1000.0 * REFILL_PER_SECOND);
        last = now;
        if (tokens >= 1) {
            tokens -= 1;
            return true;
        }
        return false;
    }

    public synchronized void pause(Duration duration) {
        Instant until = clock.instant().plus(duration);
        if (until.isAfter(pausedUntil)) {
            pausedUntil = until;
        }
    }
}
