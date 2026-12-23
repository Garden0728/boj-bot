package dev.bojbot.demo;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 가짜 사용자들이 무작위로 문제를 푸는 세계. 가짜 solved.ac가 여기서 피드를 읽는다. */
@Slf4j
@Component
@Profile("demo")
public class DemoWorld {

    static final int KEEP_EVENTS = 200;

    private final DemoProperties properties;
    private final Clock clock;
    private final Map<String, Deque<Event>> feeds = new ConcurrentHashMap<>();
    private final AtomicLong eventIds = new AtomicLong(1_000_000);
    private final AtomicLong solves = new AtomicLong();

    public DemoWorld(DemoProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        for (String handle : handles()) {
            feeds.put(handle, new ConcurrentLinkedDeque<>());
        }
    }

    public List<String> handles() {
        List<String> handles = new ArrayList<>();
        for (int i = 1; i <= properties.users(); i++) {
            handles.add("demo%02d".formatted(i));
        }
        return handles;
    }

    @Scheduled(fixedRate = 1000)
    public void tick() {
        double perSecond = properties.solvesPerUserPerHour() / 3600.0;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Instant now = clock.instant();
        feeds.forEach((handle, feed) -> {
            if (random.nextDouble() < perSecond) {
                int problemId = random.nextInt(1000, 31000);
                // 진짜 solved.ac처럼 번호가 시간 순서와 조금씩 어긋나게 준다(가까운 것끼리 앞뒤가 바뀜).
                long id = eventIds.incrementAndGet() * 1_000 + random.nextInt(-2_000, 2_000);
                feed.addFirst(new Event(id, problemId, random.nextInt(1, 21),
                        "데모 문제 " + problemId, now));
                while (feed.size() > KEEP_EVENTS) {
                    feed.pollLast();
                }
                solves.incrementAndGet();
            }
        });
    }

    /** 최신순. 없는 사용자면 null. before가 있으면 그 이벤트 다음(더 오래된 쪽)부터. */
    public List<Event> feed(String handle, int limit, String before) {
        Deque<Event> feed = feeds.get(handle);
        if (feed == null) {
            return null;
        }
        var stream = feed.stream();
        if (before != null) {
            List<Event> all = List.copyOf(feed);
            int from = 0;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).cursor().equals(before)) {
                    from = i + 1;
                    break;
                }
            }
            stream = all.subList(from, all.size()).stream();
        }
        return stream.limit(limit + 1L).toList();
    }

    public long totalSolves() {
        return solves.get();
    }

    public record Event(long id, int problemId, int level, String title, Instant occurredAt) {

        /** 진짜 solved.ac nextCursor와 같은 모양: "시각(ms)_id". */
        public String cursor() {
            return occurredAt.toEpochMilli() + "_" + id;
        }
    }
}
