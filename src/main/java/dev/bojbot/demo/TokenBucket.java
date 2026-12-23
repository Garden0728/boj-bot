package dev.bojbot.demo;

import java.time.Clock;

/** solved.ac 문서의 호출 한도와 같은 토큰 버킷. capacity개에서 시작해 초당 refillPerSecond개씩 찬다. */
public class TokenBucket {

    private final long capacity;
    private final double refillPerSecond;
    private final Clock clock;
    private double tokens;
    private long lastRefillNanos;

    public TokenBucket(long capacity, double refillPerSecond, Clock clock) {
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.clock = clock;
        this.tokens = capacity;
        this.lastRefillNanos = nanos();
    }

    public synchronized Result tryTake() {
        refill();
        if (tokens >= 1) {
            tokens -= 1;
            return new Result(true, (long) Math.floor(tokens), 0);
        }
        long wait = (long) Math.ceil((1 - tokens) / refillPerSecond);
        return new Result(false, 0, Math.max(1, wait));
    }

    private void refill() {
        long now = nanos();
        double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
        tokens = Math.min(capacity, tokens + elapsedSeconds * refillPerSecond);
        lastRefillNanos = now;
    }

    private long nanos() {
        java.time.Instant i = clock.instant();
        return i.getEpochSecond() * 1_000_000_000L + i.getNano();
    }

    public record Result(boolean allowed, long remaining, long retryAfterSeconds) {
    }
}
