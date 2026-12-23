package dev.bojbot.experiment;

import static org.assertj.core.api.Assertions.assertThat;

import dev.bojbot.collect.SolveRecorder;
import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solve.data.repository.SolveRecordRepository;
import dev.bojbot.solvedac.dto.ActivityEvent;
import dev.bojbot.solvedac.dto.ActivityFeed;
import dev.bojbot.solvedac.dto.Problem;
import dev.bojbot.solvedac.dto.ProblemTitle;
import dev.bojbot.support.IntegrationTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 이벤트 번호 순서 실험. 진짜 solved.ac는 이벤트 id가 시간 순서와 맞지 않는다(2026-12-22 실제 피드에서 확인).
 * 시간 순서대로 풀이가 생기지만 id는 뒤섞인 피드를 수집 바퀴마다 넣고, 알림이 몇 개 빠지는지 센다.
 * 결과는 build/experiments/event-order.txt에 남긴다.
 */
class EventOrderExperimentTest extends IntegrationTest {

    static final int ROUNDS = 100;
    static final int SOLVES_PER_ROUND = 2;
    static final long SEED = 42L;

    @Autowired MemberRepository memberRepository;
    @Autowired SolveRecordRepository solveRecordRepository;
    @Autowired OutboxMessageRepository outboxMessageRepository;
    @Autowired SolveRecorder solveRecorder;

    @BeforeEach
    void clean() {
        outboxMessageRepository.deleteAll();
        solveRecordRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    void 번호가_시간_순서와_다를_때_알림이_빠지는지() throws IOException {
        Result sequential = run("번호가 시간 순서대로 (가짜 solved.ac)", Order.SEQUENTIAL);
        clean();
        Result local = run("가까운 번호끼리만 앞뒤 바뀜", Order.LOCAL_SWAP);
        clean();
        Result shuffled = run("번호가 완전히 뒤섞임", Order.SHUFFLED);

        List<String> report = new ArrayList<>();
        report.add("수집 %d바퀴, 바퀴마다 새 풀이 %d개, seed %d".formatted(ROUNDS, SOLVES_PER_ROUND, SEED));
        report.add("%-30s %6s %6s %6s".formatted("피드", "풀이", "알림", "유실"));
        for (Result r : List.of(sequential, local, shuffled)) {
            report.add("%-30s %6d %6d %6d".formatted(r.name, r.solves, r.notified, r.solves - r.notified));
        }
        Path out = Path.of("build/experiments/event-order.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, String.join("\n", report) + "\n");
        report.forEach(System.out::println);

        assertThat(sequential.notified).isEqualTo(sequential.solves);
        assertThat(local.notified).isEqualTo(local.solves);
        assertThat(shuffled.notified).isEqualTo(shuffled.solves);
    }

    private Result run(String name, Order order) {
        Random random = new Random(SEED);
        Instant t = Instant.parse("2026-12-22T00:00:00Z");
        Member member = memberRepository.save(new Member("U1", "chulsoo", t));
        List<ActivityEvent> all = new ArrayList<>();
        Set<Long> usedIds = new HashSet<>();
        long sequentialId = 23_000_000;

        all.add(event(nextId(order, random, usedIds, ++sequentialId), 0, t));
        solveRecorder.record(member.getId(), feed(all)); // 시작 지점

        int solves = 0;
        for (int round = 1; round <= ROUNDS; round++) {
            for (int k = 0; k < SOLVES_PER_ROUND; k++) {
                t = t.plus(Duration.ofSeconds(20 + random.nextInt(20)));
                all.add(event(nextId(order, random, usedIds, ++sequentialId), round * 10 + k, t));
                solves++;
            }
            solveRecorder.record(member.getId(), feed(all));
        }
        return new Result(name, solves, (int) outboxMessageRepository.count());
    }

    /** 진짜처럼 최신순 100개만 준다. */
    private static ActivityFeed feed(List<ActivityEvent> all) {
        List<ActivityEvent> latest = all.stream()
                .sorted(Comparator.comparing(ActivityEvent::occurredAt).reversed())
                .limit(100)
                .toList();
        return new ActivityFeed(latest, null);
    }

    enum Order {
        /** 가짜 solved.ac가 주던 방식. 시간 순서대로 커진다. */
        SEQUENTIAL,
        /** 대체로 커지지만 가까운 것끼리 앞뒤가 바뀐다. 실제 피드의 같은 날 풀이들에서 본 모양. */
        LOCAL_SWAP,
        /** 시간과 상관없다. 실제 피드에서 2025년 풀이가 2026년 풀이보다 번호가 컸던 경우를 극단으로 늘린 것. */
        SHUFFLED
    }

    private static long nextId(Order order, Random random, Set<Long> used, long sequential) {
        long id;
        do {
            id = switch (order) {
                case SEQUENTIAL -> sequential;
                case LOCAL_SWAP -> sequential * 1_000 + random.nextInt(4_000) - 2_000;
                case SHUFFLED -> 23_000_000L + random.nextInt(1_000_000);
            };
        } while (!used.add(id));
        return id;
    }

    private static ActivityEvent event(long id, int n, Instant at) {
        return new ActivityEvent(id, ActivityEvent.TYPE_SOLVED, at.atOffset(ZoneOffset.UTC).toString(),
                new Problem(10_000 + n, 5, List.of(new ProblemTitle("ko", "문제" + n, true))));
    }

    record Result(String name, int solves, int notified) {
    }
}
