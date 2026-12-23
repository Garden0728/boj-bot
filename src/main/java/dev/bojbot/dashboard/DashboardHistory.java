package dev.bojbot.dashboard;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 2초마다 스냅샷을 찍어 최근 10분을 메모리에 둔다.
 * 화면을 새로 열거나 새로고침해도 서버가 켜져 있던 동안의 그래프를 바로 그릴 수 있다.
 * 서버를 재시작하면 비워진다. 오래 남길 기록은 Prometheus 같은 곳의 일이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DashboardHistory {

    static final Duration KEEP = Duration.ofMinutes(10);

    private final DashboardService dashboardService;
    private final Deque<Point> points = new ArrayDeque<>();
    private volatile DashboardSnapshot latest;

    @Scheduled(fixedRateString = "${dashboard.sample-interval:PT2S}")
    public void sample() {
        try {
            record(dashboardService.snapshot());
        } catch (RuntimeException e) {
            log.warn("대시보드 스냅샷 실패: {}", e.getMessage());
        }
    }

    synchronized void record(DashboardSnapshot snapshot) {
        latest = snapshot;
        points.addLast(Point.from(snapshot));
        Instant cutoff = snapshot.generatedAt().minus(KEEP);
        while (!points.isEmpty() && points.peekFirst().t().isBefore(cutoff)) {
            points.pollFirst();
        }
    }

    public DashboardSnapshot latest() {
        return latest;
    }

    public synchronized List<Point> points() {
        return new ArrayList<>(points);
    }

    /** 그래프 한 점. 화면의 HistoryPoint와 같은 모양. */
    public record Point(Instant t, Long rateRemaining, long pending, long sending, int ok, int rateLimited,
                        int serverError) {

        static Point from(DashboardSnapshot s) {
            var lastMinute = s.solvedAc().lastMinute();
            return new Point(s.generatedAt(),
                    s.solvedAc().rateRemaining() >= 0 ? s.solvedAc().rateRemaining() : null,
                    Math.max(0, s.outbox().pending()),
                    Math.max(0, s.outbox().sending()),
                    lastMinute.getOrDefault("OK", 0),
                    lastMinute.getOrDefault("RATE_LIMITED", 0),
                    lastMinute.getOrDefault("SERVER_ERROR", 0));
        }
    }
}
