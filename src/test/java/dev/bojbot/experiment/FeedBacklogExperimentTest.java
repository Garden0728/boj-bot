package dev.bojbot.experiment;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import dev.bojbot.collect.CollectService;
import dev.bojbot.collect.CollectorProperties;
import dev.bojbot.collect.SolveRecorder;
import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.data.entity.OutboxMessage;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solve.data.repository.SolveRecordRepository;
import dev.bojbot.solvedac.SolvedAcClient;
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
 * 밀린 피드 실험. 장애 동안 풀이 N개가 밀렸다가 solved.ac가 돌아온 상황.
 * 진짜 피드처럼 풀이마다 레이팅 이벤트가 하나씩 섞이고(실제 공개 피드 40개 중 풀이 21, 레이팅 18), 번호는 앞뒤가 조금씩 바뀐다.
 * 가짜 solved.ac는 진짜와 같은 방식으로 페이지를 준다(nextCursor "시각_id", before로 다음 장).
 *
 * 고치기 전: 한 장(limit 100)만 읽고 커서를 옮긴다 (2026-12-22까지의 CollectService)
 * 고친 뒤: limit 500으로 lastSeenAt에 닿을 때까지 넘기고, 한 바퀴 최대 5장, 못 다 읽으면 다음 바퀴에 이어 읽는다
 * 결과는 build/experiments/feed-backlog.txt
 */
class FeedBacklogExperimentTest extends IntegrationTest {

    static final int[] BACKLOGS = {50, 100, 300, 1000, 3000};
    static final int HISTORY = 30;
    static final int MAX_ROUNDS = 20;
    static final long SEED = 42L;
    static final String HANDLE = "chulsoo";
    static final Instant T0 = Instant.parse("2026-12-22T00:00:00Z");

    @Autowired MemberRepository memberRepository;
    @Autowired SolveRecordRepository solveRecordRepository;
    @Autowired OutboxMessageRepository outboxMessageRepository;
    @Autowired SolveRecorder solveRecorder;
    @Autowired SolvedAcClient solvedAcClient;
    @Autowired dev.bojbot.solvedac.oauth.UserTokenService userTokenService;

    @BeforeEach
    void clean() {
        outboxMessageRepository.deleteAll();
        solveRecordRepository.deleteAll();
        memberRepository.deleteAll();
        solvedAc.resetAll();
    }

    @Test
    void 밀린_풀이를_빠짐없이_읽는지() throws IOException {
        List<String> report = new ArrayList<>();
        report.add("풀이마다 레이팅 이벤트 1개, 장애 전 기록 %d개, 번호 앞뒤 섞임, seed %d".formatted(HISTORY, SEED));
        report.add("%8s | %-22s | %-40s".formatted("밀린 풀이", "고치기 전 (limit 100, 1장)", "고친 뒤 (limit 500, 바퀴당 5장)"));
        report.add("%8s | %6s %6s %6s | %6s %6s %6s %6s %8s".formatted(
                "", "유실", "호출", "바퀴", "유실", "호출", "바퀴", "중복", "순서뒤집힘"));
        List<Row> rows = new ArrayList<>();
        for (int backlog : BACKLOGS) {
            Result before = runOld(backlog);
            clean();
            Result after = runNew(backlog);
            clean();
            rows.add(new Row(backlog, before, after));
            report.add("%8d | %6d %6d %6d | %6d %6d %6d %6d %8d".formatted(backlog,
                    before.lost, before.calls, before.rounds,
                    after.lost, after.calls, after.rounds, after.duplicated, after.orderInversions));
        }
        Path out = Path.of("build/experiments/feed-backlog.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, String.join("\n", report) + "\n");
        report.forEach(System.out::println);

        for (Row row : rows) {
            assertThat(row.after.lost).as("밀린 풀이 %d", row.backlog).isZero();
            assertThat(row.after.duplicated).as("밀린 풀이 %d", row.backlog).isZero();
        }
    }

    /** 고치기 전 동작: 바퀴마다 최신 100개 한 장만 읽고 저장, 커서는 그 장의 가장 늦은 시각으로. */
    private Result runOld(int backlog) {
        Member member = setUp(backlog, 100);
        int rounds = 0;
        for (int i = 0; i < 3; i++) {
            ActivityFeed feed = solvedAcClient.fetchActivityFeed(HANDLE, 100);
            solveRecorder.record(member.getId(), feed);
            rounds++;
        }
        return result(backlog, rounds);
    }

    /** 고친 뒤: 진짜 CollectService. 밀린 게 다 끝날 때까지 바퀴를 돈다. */
    private Result runNew(int backlog) {
        Member member = setUp(backlog, 500);
        CollectService service = new CollectService(solvedAcClient, solveRecorder, CollectorProperties.paging(500, 5), userTokenService);
        int rounds = 0;
        do {
            service.collect(memberRepository.findById(member.getId()).orElseThrow());
            rounds++;
        } while (memberRepository.findById(member.getId()).orElseThrow().backfilling() && rounds < MAX_ROUNDS);
        return result(backlog, rounds);
    }

    /** 장애 전 기록으로 시작 지점을 잡고, 장애 뒤 피드(밀린 풀이 포함)를 가짜 solved.ac에 올린다. */
    private Member setUp(int backlog, int limit) {
        Random random = new Random(SEED);
        Set<Long> ids = new HashSet<>();
        long seq = 1_000;
        List<ActivityEvent> history = new ArrayList<>();
        for (int i = HISTORY; i >= 1; i--) {
            history.add(event(nextId(random, ids, ++seq), "solved", -i, T0.minus(Duration.ofHours(i))));
        }
        Member member = memberRepository.save(new Member("U1", HANDLE, T0));
        solveRecorder.record(member.getId(), new ActivityFeed(history, null)); // 시작 지점(장애 전)

        List<ActivityEvent> all = new ArrayList<>(history);
        Instant t = T0;
        for (int n = 1; n <= backlog; n++) {
            t = t.plusSeconds(30);
            all.add(event(nextId(random, ids, ++seq), "solved", n, t));
            all.add(event(nextId(random, ids, ++seq), "rating", n, t.plusSeconds(1)));
        }
        all.sort(Comparator.comparing(ActivityEvent::occurredAtInstant).reversed());
        stubPages(all, limit);
        solvedAc.resetRequests();
        return member;
    }

    /** 진짜 solved.ac처럼 페이지를 나눠 준다. 첫 장은 before 없이, 다음 장은 앞 장 nextCursor로. */
    private void stubPages(List<ActivityEvent> newestFirst, int limit) {
        String before = null;
        for (int from = 0; from < newestFirst.size(); from += limit) {
            List<ActivityEvent> page = newestFirst.subList(from, Math.min(from + limit, newestFirst.size()));
            ActivityEvent last = page.getLast();
            boolean more = from + limit < newestFirst.size();
            String next = more ? last.occurredAtInstant().toEpochMilli() + "_" + last.id() : null;
            var request = get(urlPathEqualTo("/api/v4/users/" + HANDLE + "/activity/feed"))
                    .withQueryParam("limit", equalTo(String.valueOf(limit)))
                    .withQueryParam("before", before == null ? absent() : equalTo(before));
            solvedAc.stubFor(request.willReturn(okJson(json(page, next))));
            before = next;
        }
    }

    private Result result(int backlog, int rounds) {
        List<OutboxMessage> messages = outboxMessageRepository.findAll(org.springframework.data.domain.Sort.by("id"));
        Set<String> unique = new HashSet<>();
        int duplicated = 0;
        for (OutboxMessage m : messages) {
            if (!unique.add(m.getText())) {
                duplicated++;
            }
        }
        int inversions = 0;
        for (int i = 1; i < messages.size(); i++) {
            if (messages.get(i).getOccurredAt().isBefore(messages.get(i - 1).getOccurredAt())) {
                inversions++;
            }
        }
        int calls = solvedAc.getAllServeEvents().size();
        return new Result(backlog - unique.size(), duplicated, calls, rounds, inversions);
    }

    private static long nextId(Random random, Set<Long> used, long seq) {
        long id;
        do {
            id = seq * 1_000 + random.nextInt(4_000) - 2_000;
        } while (!used.add(id));
        return id;
    }

    private static ActivityEvent event(long id, String type, int n, Instant at) {
        Problem problem = "solved".equals(type)
                ? new Problem(10_000 + n + 5_000, 5, List.of(new ProblemTitle("ko", "문제" + n, true)))
                : null;
        return new ActivityEvent(id, type, at.atOffset(ZoneOffset.UTC).toString(), problem);
    }

    private static String json(List<ActivityEvent> events, String nextCursor) {
        StringBuilder sb = new StringBuilder("{\"events\": [");
        for (int i = 0; i < events.size(); i++) {
            ActivityEvent e = events.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"id\": ").append(e.id()).append(", \"type\": \"").append(e.type())
                    .append("\", \"occurredAt\": \"").append(e.occurredAt()).append("\", \"problem\": ");
            if (e.problem() == null) {
                sb.append("null");
            } else {
                sb.append("{\"problemId\": ").append(e.problem().problemId()).append(", \"level\": 5, \"titles\": [{\"language\": \"ko\", \"title\": \"")
                        .append(e.problem().displayTitle()).append("\", \"isOriginal\": true}]}");
            }
            sb.append('}');
        }
        sb.append("], \"nextCursor\": ").append(nextCursor == null ? "null" : "\"" + nextCursor + "\"").append('}');
        return sb.toString();
    }

    record Result(int lost, int duplicated, int calls, int rounds, int orderInversions) {
    }

    record Row(int backlog, Result before, Result after) {
    }
}
