package dev.bojbot.dashboard;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 대시보드 실시간 탭. 한 번 받기(GET), 최근 10분 기록(history), 2초마다 밀어주기(SSE). */
@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private static final long EMITTER_TIMEOUT_MS = Duration.ofMinutes(30).toMillis();

    private final DashboardService dashboardService;
    private final DashboardHistory history;
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    @GetMapping
    public DashboardSnapshot snapshot() {
        return dashboardService.snapshot();
    }

    @GetMapping("/history")
    public List<DashboardHistory.Point> history() {
        return history.points();
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() throws IOException {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        DashboardSnapshot first = history.latest() != null ? history.latest() : dashboardService.snapshot();
        emitter.send(SseEmitter.event().name("snapshot").data(first, MediaType.APPLICATION_JSON));
        return emitter;
    }

    /** 기록이 찍은 최신 스냅샷을 그대로 보낸다. 같은 값을 두 번 계산하지 않으려고. */
    @Scheduled(fixedRateString = "${dashboard.push-interval:PT2S}", initialDelay = 1000)
    public void push() {
        DashboardSnapshot snapshot = history.latest();
        if (emitters.isEmpty() || snapshot == null) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("snapshot").data(snapshot, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                emitters.remove(emitter);
            }
        }
    }
}
