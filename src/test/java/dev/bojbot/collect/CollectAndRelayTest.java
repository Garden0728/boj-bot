package dev.bojbot.collect;

import static dev.bojbot.support.FeedStubs.solve;
import static dev.bojbot.support.FeedStubs.stubFeed;
import static dev.bojbot.support.FeedStubs.stubStatus;
import static org.assertj.core.api.Assertions.assertThat;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.OutboxRelay;
import dev.bojbot.notification.data.entity.OutboxStatus;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solve.data.repository.SolveRecordRepository;
import dev.bojbot.support.FakeNotifier;
import dev.bojbot.support.IntegrationTest;
import dev.bojbot.support.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CollectAndRelayTest extends IntegrationTest {

    @Autowired MemberRepository memberRepository;
    @Autowired SolveRecordRepository solveRecordRepository;
    @Autowired OutboxMessageRepository outboxMessageRepository;
    @Autowired FixedIntervalCollector collector;
    @Autowired OutboxRelay relay;
    @Autowired FakeNotifier notifier;
    @Autowired MutableClock clock;

    @BeforeEach
    void clean() {
        outboxMessageRepository.deleteAll();
        solveRecordRepository.deleteAll();
        memberRepository.deleteAll();
        notifier.reset();
        solvedAc.resetAll();
    }

    private Member registerAndBaseline(String slackUserId, String handle) {
        Member member = memberRepository.save(new Member(slackUserId, handle, clock.instant()));
        stubFeed(solvedAc, handle, solve(10, 1000, 1, "A+B"));
        collector.collectAll();
        return member;
    }

    @Test
    void 처음_연동한_사람은_과거_풀이로_알림이_생기지_않는다() {
        memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        stubFeed(solvedAc, "chulsoo", solve(10, 1000, 1, "A+B"), solve(11, 1001, 1, "A-B"));

        collector.collectAll();

        assertThat(outboxMessageRepository.count()).isZero();
        assertThat(memberRepository.findAll().getFirst().getLastSeenAt())
                .isEqualTo(java.time.OffsetDateTime.parse(dev.bojbot.support.FeedStubs.occurredAt(11)).toInstant());
    }

    @Test
    void 새로_푼_문제는_알림_하나가_되어_발송된다() {
        registerAndBaseline("U1", "chulsoo");
        stubFeed(solvedAc, "chulsoo", solve(10, 1000, 1, "A+B"), solve(12, 1753, 12, "최단경로"));

        collector.collectAll();
        relay.relayAll();

        assertThat(notifier.delivered()).containsExactly(
                "chulsoo 님이 <https://www.acmicpc.net/problem/1753|1753번 최단경로> 해결 (Gold IV)");
        assertThat(outboxMessageRepository.countByStatus(OutboxStatus.SENT)).isEqualTo(1);
    }

    @Test
    void 같은_피드를_두_번_수집해도_알림은_하나다() {
        registerAndBaseline("U1", "chulsoo");
        stubFeed(solvedAc, "chulsoo", solve(10, 1000, 1, "A+B"), solve(12, 1753, 12, "최단경로"));

        collector.collectAll();
        collector.collectAll();
        relay.relayAll();
        relay.relayAll();

        assertThat(solveRecordRepository.count()).isEqualTo(2); // 시작 지점에서 "이미 본 것"으로 적은 1개 + 새 풀이 1개
        assertThat(notifier.delivered()).hasSize(1);
    }

    @Test
    void 전송이_실패하면_백오프_뒤_다시_보내고_뒤의_알림이_앞지르지_않는다() {
        registerAndBaseline("U1", "chulsoo");
        stubFeed(solvedAc, "chulsoo", solve(10, 1000, 1, "A+B"),
                solve(12, 1753, 12, "최단경로"), solve(13, 1001, 1, "A-B"));
        collector.collectAll();
        notifier.failNext(2);

        relay.relayAll();                       // 1번째 시도 실패, 1초 뒤로
        assertThat(notifier.delivered()).isEmpty();
        relay.relayAll();                       // 아직 1초 안 지남, 시도 안 함
        assertThat(notifier.attempts()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(1));
        relay.relayAll();                       // 2번째 시도 실패, 2초 뒤로
        clock.advance(Duration.ofSeconds(2));
        relay.relayAll();                       // 3번째 시도 성공, 뒤의 알림도 이어서

        assertThat(notifier.delivered()).hasSize(2);
        assertThat(notifier.delivered().get(0)).contains("1753번");
        assertThat(notifier.delivered().get(1)).contains("1001번");
        assertThat(notifier.attempts()).isEqualTo(4);
    }

    @Test
    void solved_ac가_한_사람에게_실패해도_다음_사람은_수집한다() {
        registerAndBaseline("U1", "chulsoo");
        registerAndBaseline("U2", "younghee");
        stubStatus(solvedAc, "chulsoo", 503);
        stubFeed(solvedAc, "younghee", solve(10, 1000, 1, "A+B"), solve(20, 2557, 1, "Hello World"));

        FixedIntervalCollector.RoundResult round = collector.collectAll();

        assertThat(round.failed()).isEqualTo(1);
        assertThat(round.checked()).isEqualTo(1);
        assertThat(round.saved()).isEqualTo(1);
    }

    @Test
    void 보낸_직후_상태를_못_적고_죽어도_다시_켜지면_확인만_하고_다시_보내지_않는다() {
        registerAndBaseline("U1", "chulsoo");
        stubFeed(solvedAc, "chulsoo", solve(10, 1000, 1, "A+B"), solve(12, 1753, 12, "최단경로"));
        collector.collectAll();

        // 보내기 직전 SENDING을 적고 슬랙에 보냈는데, SENT를 적기 전에 죽은 상황을 만든다
        var message = outboxMessageRepository.findAll().getFirst();
        message.markSending();
        outboxMessageRepository.save(message);
        notifier.send(message.getDedupKey(), message.getText());

        relay.relayAll(); // 다시 켜진 뒤의 첫 발송

        assertThat(notifier.delivered()).hasSize(1);
        assertThat(notifier.historyLookups()).isEqualTo(1);
        assertThat(outboxMessageRepository.countByStatus(OutboxStatus.SENT)).isEqualTo(1);
    }

    @Test
    void 보내기_직전에_죽었으면_확인해_보고_없으니_보낸다() {
        registerAndBaseline("U1", "chulsoo");
        stubFeed(solvedAc, "chulsoo", solve(10, 1000, 1, "A+B"), solve(12, 1753, 12, "최단경로"));
        collector.collectAll();

        var message = outboxMessageRepository.findAll().getFirst();
        message.markSending();
        outboxMessageRepository.save(message);

        relay.relayAll();

        assertThat(notifier.delivered()).hasSize(1);
        assertThat(notifier.historyLookups()).isEqualTo(1);
    }

    @Test
    void 번호가_시간_순서와_달라도_새_풀이를_빠뜨리지_않는다() {
        Member member = memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        String feed = """
                {"events": [
                  {"id": 23220487, "type": "solved", "occurredAt": "2026-07-04T08:42:05.000Z",
                   "problem": {"problemId": 100123, "level": 8, "titles": [{"language": "ko", "title": "늦게 푼 문제", "isOriginal": true}]}},
                  {"id": 23224388, "type": "solved", "occurredAt": "2026-07-04T08:14:02.000Z",
                   "problem": {"problemId": 100122, "level": 8, "titles": [{"language": "ko", "title": "먼저 푼 문제", "isOriginal": true}]}}
                ], "nextCursor": null}
                """;
        // 실제 피드에서 본 순서 그대로: 08:14 풀이 번호가 08:42 풀이 번호보다 크다
        solvedAc.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(
                        com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/api/v4/users/chulsoo/activity/feed"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.okJson("""
                        {"events": [{"id": 23224388, "type": "solved", "occurredAt": "2026-07-04T08:14:02.000Z",
                          "problem": {"problemId": 100122, "level": 8, "titles": [{"language": "ko", "title": "먼저 푼 문제", "isOriginal": true}]}}],
                         "nextCursor": null}
                        """)));
        collector.collectAll(); // 시작 지점: 08:14
        solvedAc.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(
                        com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/api/v4/users/chulsoo/activity/feed"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.okJson(feed)));

        collector.collectAll();
        relay.relayAll();

        assertThat(notifier.delivered()).hasSize(1);
        assertThat(notifier.delivered().getFirst()).contains("100123번");
        assertThat(member.getId()).isNotNull();
    }
}
