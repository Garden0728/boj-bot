package dev.bojbot.collect;

import java.time.Duration;
import java.time.Instant;

/**
 * 시간 지역성: 최근 hotWindow 안에 푼 사람은 또 풀 확률이 높아서 자주(hot), 아니면 덜 자주(cold) 확인한다.
 * 2026-12-22 공개 피드 측정: 풀이 간격의 11.6~15.7%가 30분 이내, 같은 평균의 무작위라면 0.2~0.6%(docs/records 8번).
 */
public record CheckPolicy(Duration hotInterval, Duration coldInterval, Duration hotWindow) {

    public static CheckPolicy from(CollectorProperties p) {
        return new CheckPolicy(p.hotInterval(), p.coldInterval(), p.hotWindow());
    }

    public Duration interval(Instant lastSolvedAt, Instant now) {
        if (lastSolvedAt != null && Duration.between(lastSolvedAt, now).compareTo(hotWindow) < 0) {
            return hotInterval;
        }
        return coldInterval;
    }
}
