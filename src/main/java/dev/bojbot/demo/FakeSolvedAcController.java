package dev.bojbot.demo;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 데모용 가짜 solved.ac. 진짜와 같은 모양의 활동 피드와 같은 호출 한도(600, 초당 2 충전)를 흉내 낸다.
 * DemoFaults로 장애를 낼 수 있다.
 */
@RestController
@Profile("demo")
@RequestMapping("/fake-solvedac/api/v4/users")
public class FakeSolvedAcController {

    private final DemoWorld world;
    private final DemoFaults faults;
    private final TokenBucket bucket;

    public FakeSolvedAcController(DemoWorld world, DemoFaults faults, Clock clock) {
        this.world = world;
        this.faults = faults;
        this.bucket = new TokenBucket(600, 2.0, clock);
    }

    @GetMapping("/{handle}/activity/feed")
    public ResponseEntity<?> feed(@PathVariable String handle, @RequestParam(defaultValue = "50") int limit,
                                  @RequestParam(required = false) String before)
            throws InterruptedException {
        if (faults.solvedAcDelayMs() > 0) {
            Thread.sleep(faults.solvedAcDelayMs());
        }
        if (faults.solvedAcDown() || ThreadLocalRandom.current().nextDouble() < faults.solvedAcErrorRate()) {
            return ResponseEntity.status(503).build();
        }
        TokenBucket.Result take = bucket.tryTake();
        if (!take.allowed()) {
            return ResponseEntity.status(429)
                    .header("Retry-After", String.valueOf(take.retryAfterSeconds()))
                    .header("X-RateLimit-Limit", "600")
                    .header("X-RateLimit-Remaining", "0")
                    .build();
        }
        int pageSize = Math.min(limit, 500);
        List<DemoWorld.Event> fetched = world.feed(handle, pageSize, before);
        if (fetched == null) {
            return ResponseEntity.notFound().build();
        }
        // 한 개 더 받아서 다음 페이지가 있는지 본다. 있으면 이번 페이지 마지막 이벤트가 nextCursor.
        List<DemoWorld.Event> events = fetched.size() > pageSize ? fetched.subList(0, pageSize) : fetched;
        String nextCursor = fetched.size() > pageSize ? events.getLast().cursor() : null;
        List<Map<String, Object>> body = events.stream().map(e -> Map.<String, Object>of(
                "id", e.id(),
                "type", "solved",
                "occurredAt", e.occurredAt().atOffset(ZoneOffset.ofHours(9)).toString(),
                "problem", Map.of(
                        "problemId", e.problemId(),
                        "level", e.level(),
                        "titles", List.of(Map.of("language", "ko", "title", e.title(), "isOriginal", true)))))
                .toList();
        java.util.HashMap<String, Object> response = new java.util.HashMap<>();
        response.put("events", body);
        response.put("nextCursor", nextCursor);
        return ResponseEntity.ok()
                .header("X-RateLimit-Limit", "600")
                .header("X-RateLimit-Remaining", String.valueOf(take.remaining()))
                .body(response);
    }
}
