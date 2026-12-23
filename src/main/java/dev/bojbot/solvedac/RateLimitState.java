package dev.bojbot.solvedac;

import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/**
 * 마지막 응답에 실려 온 호출 한도. 수집기가 속도를 조절할 때 보고, 나중에 메트릭으로 내보낸다.
 * 값을 아직 모르면 -1.
 */
@Component
public class RateLimitState {

    private final AtomicLong limit = new AtomicLong(-1);
    private final AtomicLong remaining = new AtomicLong(-1);

    void update(HttpHeaders headers) {
        parse(headers.getFirst("X-RateLimit-Limit"), limit);
        parse(headers.getFirst("X-RateLimit-Remaining"), remaining);
    }

    private static void parse(String value, AtomicLong target) {
        if (value == null) {
            return;
        }
        try {
            target.set(Long.parseLong(value.trim()));
        } catch (NumberFormatException ignored) {
            // 모르는 형식이면 이전 값을 둔다
        }
    }

    public long limit() {
        return limit.get();
    }

    public long remaining() {
        return remaining.get();
    }
}
