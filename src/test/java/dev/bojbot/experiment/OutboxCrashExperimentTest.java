package dev.bojbot.experiment;

import static org.assertj.core.api.Assertions.assertThat;

import dev.bojbot.collect.SolveMessageFormatter;
import dev.bojbot.collect.SolveRecorder;
import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.OutboxRelay;
import dev.bojbot.notification.data.entity.OutboxStatus;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solve.data.entity.SolveRecord;
import dev.bojbot.solve.data.repository.SolveRecordRepository;
import dev.bojbot.solvedac.dto.ActivityEvent;
import dev.bojbot.solvedac.dto.ActivityFeed;
import dev.bojbot.solvedac.dto.Problem;
import dev.bojbot.solvedac.dto.ProblemTitle;
import dev.bojbot.support.FakeNotifier;
import dev.bojbot.support.IntegrationTest;
import dev.bojbot.support.MutableClock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 크래시 주입 실험. 풀이 300개를 처리하면서 30% 확률로 "서버가 죽는" 지점을 넣고,
 * 바로 보내는 방식 두 가지, 아웃박스, 아웃박스 + 전송 확인에서 알림이 몇 개 사라지고 몇 개 중복되는지 센다.
 * 결과는 build/experiments/outbox-crash.txt에 남긴다.
 */
class OutboxCrashExperimentTest extends IntegrationTest {

    static final int SOLVES = 300;
    static final double CRASH_RATE = 0.3;
    static final long SEED = 42L;

    @Autowired MemberRepository memberRepository;
    @Autowired SolveRecordRepository solveRecordRepository;
    @Autowired OutboxMessageRepository outboxMessageRepository;
    @Autowired SolveRecorder solveRecorder;
    @Autowired OutboxRelay relay;
    @Autowired FakeNotifier slack;
    @Autowired MutableClock clock;
    @Autowired TransactionTemplate tx;

    private final List<String> report = new ArrayList<>();

    @BeforeEach
    void clean() {
        outboxMessageRepository.deleteAll();
        solveRecordRepository.deleteAll();
        memberRepository.deleteAll();
        slack.reset();
    }

    /** 죽은 척하는 예외. */
    static class Crash extends RuntimeException {
        Crash() {
            super("서버가 죽었다고 치자");
        }
    }

    @Test
    void 크래시_주입_실험() throws IOException {
        Result inTx = naiveSendInsideTransaction();
        clean();
        Result afterCommit = naiveSendAfterCommit();
        clean();
        Result outbox = outbox("C. 아웃박스", false);
        clean();
        Result reconciled = outbox("D. 아웃박스 + 전송 확인", true);

        report.add("풀이 %d개, 크래시 확률 %.0f%%, seed %d".formatted(SOLVES, CRASH_RATE * 100, SEED));
        report.add("%-34s %6s %6s %6s %6s %8s".formatted("방식", "크래시", "전달", "유실", "중복", "기록조회"));
        for (Result r : List.of(inTx, afterCommit, outbox, reconciled)) {
            report.add("%-34s %6d %6d %6d %6d %8d".formatted(r.name, r.crashes, r.uniqueDelivered, r.lost,
                    r.duplicated, r.historyLookups));
        }
        Path out = Path.of("build/experiments/outbox-crash.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, String.join("\n", report) + "\n");
        report.forEach(System.out::println);
        StringBuilder json = new StringBuilder("{\"solves\": %d, \"crashRate\": %s, \"seed\": %d, \"results\": [".formatted(
                SOLVES, CRASH_RATE, SEED));
        List<Result> all = List.of(inTx, afterCommit, outbox, reconciled);
        for (int i = 0; i < all.size(); i++) {
            Result r = all.get(i);
            json.append("{\"name\": \"%s\", \"crashes\": %d, \"delivered\": %d, \"lost\": %d, \"duplicated\": %d, \"historyLookups\": %d}"
                    .formatted(r.name, r.crashes, r.uniqueDelivered, r.lost, r.duplicated, r.historyLookups));
            if (i < all.size() - 1) {
                json.append(", ");
            }
        }
        json.append("]}\n");
        Files.writeString(Path.of("build/experiments/outbox-crash.json"), json.toString());

        assertThat(outbox.lost).isZero();
        assertThat(reconciled.lost).isZero();
        assertThat(reconciled.duplicated).isZero();
    }

    /** 방식 A: 트랜잭션 안에서 저장하고 바로 보낸다. 보낸 뒤 커밋 전에 죽으면 롤백되고 다시 보낸다. */
    private Result naiveSendInsideTransaction() {
        Random random = new Random(SEED);
        int crashes = 0;
        for (int i = 1; i <= SOLVES; i++) {
            ActivityEvent event = event(i);
            boolean crashBeforeCommit = random.nextDouble() < CRASH_RATE;
            if (crashBeforeCommit) {
                crashes++;
            }
            boolean done = false;
            while (!done) {
                final boolean crashNow = crashBeforeCommit;
                try {
                    tx.executeWithoutResult(status -> {
                        if (solveRecordRepository.existsByEventId(event.id())) {
                            return;
                        }
                        solveRecordRepository.save(record(event));
                        slack.send("solve:" + event.id(), text(event));
                        if (crashNow) {
                            throw new Crash();
                        }
                    });
                    done = true;
                } catch (Crash e) {
                    crashBeforeCommit = false; // 재시작 뒤에는 다시 처리한다
                }
            }
        }
        return Result.of("A. 트랜잭션 안에서 바로 전송", crashes, slack.delivered(), SOLVES, 0);
    }

    /** 방식 B: 저장을 커밋한 다음 보낸다. 커밋과 전송 사이에 죽으면 이미 처리한 풀이로 보고 넘어간다. */
    private Result naiveSendAfterCommit() {
        Random random = new Random(SEED);
        int crashes = 0;
        for (int i = 1; i <= SOLVES; i++) {
            ActivityEvent event = event(i);
            boolean crashAfterCommit = random.nextDouble() < CRASH_RATE;
            for (int attempt = 0; attempt < 2; attempt++) { // 처음 + 재시작 한 번
                Boolean saved = tx.execute(status -> {
                    if (solveRecordRepository.existsByEventId(event.id())) {
                        return false;
                    }
                    solveRecordRepository.save(record(event));
                    return true;
                });
                if (!Boolean.TRUE.equals(saved)) {
                    break;
                }
                if (crashAfterCommit) {
                    crashes++;
                    crashAfterCommit = false;
                    continue; // 죽었다. 재시작하면 위에서 이미 저장됨을 보고 넘어간다
                }
                slack.send("solve:" + event.id(), text(event));
                break;
            }
        }
        return Result.of("B. 커밋 뒤 바로 전송", crashes, slack.delivered(), SOLVES, 0);
    }

    /**
     * 방식 C, D: 아웃박스. 진짜 SolveRecorder와 OutboxRelay를 쓴다.
     * 크래시 지점 셋 중 하나를 고른다: 기록 뒤 발송 전, 전송 직전, 전송 직후 SENT 표시 전.
     * C는 받는 쪽 확인을 하지 않고(항상 "안 갔다"), D는 슬랙 채널 기록에 꼬리표가 있는지 확인한다.
     */
    private Result outbox(String name, boolean reconcile) {
        Random random = new Random(SEED);
        Member member = memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        solveRecorder.record(member.getId(), new ActivityFeed(List.of(event(0)), null)); // 시작 지점

        CrashingNotifier notifier = new CrashingNotifier(slack, reconcile);
        OutboxRelay crashingRelay = new OutboxRelay(outboxMessageRepository, notifier, clock, new dev.bojbot.notification.NotifierHealth());
        int crashes = 0;
        for (int i = 1; i <= SOLVES; i++) {
            ActivityEvent event = event(i);
            solveRecorder.record(member.getId(), new ActivityFeed(List.of(event), null));
            if (random.nextDouble() < CRASH_RATE) {
                crashes++;
                int point = random.nextInt(3);
                if (point == 0) {
                    continue; // 기록은 커밋됐고 발송 전에 죽었다. 다음 발송 때 나간다
                }
                notifier.crashNext(point == 1 ? CrashingNotifier.Mode.BEFORE_SEND : CrashingNotifier.Mode.AFTER_SEND);
            }
            crashingRelay.relayAll();
            clock.advance(Duration.ofMinutes(10)); // 재시작과 백오프 시간
        }
        while (outboxMessageRepository.countByStatus(OutboxStatus.PENDING)
                + outboxMessageRepository.countByStatus(OutboxStatus.SENDING) > 0) {
            crashingRelay.relayAll();
            clock.advance(Duration.ofMinutes(10));
        }
        return Result.of(name, crashes, slack.delivered(), SOLVES, slack.historyLookups());
    }

    private static ActivityEvent event(int i) {
        return new ActivityEvent(1_000 + i, ActivityEvent.TYPE_SOLVED, "2026-12-22T10:00:00+09:00",
                new Problem(10_000 + i, 1, List.of(new ProblemTitle("ko", "문제" + i, true))));
    }

    private static SolveRecord record(ActivityEvent e) {
        return new SolveRecord(0L, e.id(), e.problem().problemId(), e.problem().level(),
                e.problem().displayTitle(), e.occurredAtInstant());
    }

    private static String text(ActivityEvent e) {
        return SolveMessageFormatter.format("chulsoo", e.problem());
    }

    static class CrashingNotifier implements dev.bojbot.notification.Notifier {
        enum Mode { BEFORE_SEND, AFTER_SEND }

        private final FakeNotifier target;
        private final boolean reconcile;
        private Mode next;

        CrashingNotifier(FakeNotifier target, boolean reconcile) {
            this.target = target;
            this.reconcile = reconcile;
        }

        void crashNext(Mode mode) {
            next = mode;
        }

        @Override
        public void send(String dedupKey, String text) {
            Mode mode = next;
            next = null;
            if (mode == Mode.BEFORE_SEND) {
                throw new Crash();
            }
            target.send(dedupKey, text);
            if (mode == Mode.AFTER_SEND) {
                throw new Crash(); // 슬랙에는 갔는데 SENT로 못 바꾸고 죽었다
            }
        }

        @Override
        public boolean alreadyDelivered(String dedupKey, java.time.Instant since) {
            return reconcile && target.alreadyDelivered(dedupKey, since);
        }
    }

    record Result(String name, int crashes, int uniqueDelivered, int lost, int duplicated, int historyLookups) {
        static Result of(String name, int crashes, List<String> delivered, int expected, int historyLookups) {
            Map<String, Integer> counts = new HashMap<>();
            delivered.forEach(t -> counts.merge(t, 1, Integer::sum));
            int unique = counts.size();
            return new Result(name, crashes, unique, expected - unique, delivered.size() - unique, historyLookups);
        }
    }
}
