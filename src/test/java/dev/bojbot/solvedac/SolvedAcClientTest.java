package dev.bojbot.solvedac;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import dev.bojbot.solvedac.dto.ActivityEvent;
import dev.bojbot.solvedac.dto.ActivityFeed;
import dev.bojbot.solvedac.exception.SolvedAcException;
import dev.bojbot.solvedac.exception.SolvedAcRateLimitedException;
import dev.bojbot.solvedac.exception.SolvedAcRejectedException;
import dev.bojbot.solvedac.exception.SolvedAcUnavailableException;
import dev.bojbot.solvedac.exception.SolvedAcUserNotFoundException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class SolvedAcClientTest {

    @RegisterExtension
    static WireMockExtension solvedAc = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static final String FEED_PATH = "/api/v4/users/chulsoo/activity/feed";

    private static final String FEED_BODY = """
            {
              "events": [
                {"id": 30, "type": "rating", "occurredAt": "2026-12-22T10:05:00+09:00", "problem": null},
                {"id": 29, "type": "solved", "occurredAt": "2026-12-22T10:04:00+09:00",
                 "problem": {"problemId": 1000, "level": 1, "isStandard": true,
                             "titles": [{"ojId": "boj", "language": "ko", "title": "A+B", "isOriginal": true}]}},
                {"id": 27, "type": "solved", "occurredAt": "2026-12-22T09:00:00+09:00",
                 "problem": {"problemId": 1753, "level": 12,
                             "titles": [{"language": "ko", "title": "최단경로", "isOriginal": true}]}}
              ],
              "nextCursor": "abc"
            }
            """;

    private RateLimitState rateLimitState;
    private SolvedAcClient client;

    @BeforeEach
    void setUp() {
        rateLimitState = new RateLimitState();
        SolvedAcProperties properties = new SolvedAcProperties(
                solvedAc.baseUrl(), "test-client", "test-secret",
                Duration.ofMillis(500), Duration.ofMillis(500));
        client = new SolvedAcClient(properties, rateLimitState, new SolvedAcCallStats(java.time.Clock.systemUTC()));
    }

    @Test
    void 정상_응답이면_풀이_이벤트를_오래된_순서로_돌려주고_남은_한도를_기록한다() {
        solvedAc.stubFor(get(urlPathEqualTo(FEED_PATH)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withHeader("X-RateLimit-Limit", "600")
                .withHeader("X-RateLimit-Remaining", "597")
                .withBody(FEED_BODY)));

        ActivityFeed feed = client.fetchActivityFeed("chulsoo", 50);

        assertThat(feed.events()).hasSize(3);
        assertThat(feed.solvedEventsOldestFirst()).extracting(ActivityEvent::id).containsExactly(27L, 29L);
        assertThat(feed.solvedEventsOldestFirst().get(0).problem().displayTitle()).isEqualTo("최단경로");
        assertThat(rateLimitState.limit()).isEqualTo(600);
        assertThat(rateLimitState.remaining()).isEqualTo(597);

        solvedAc.verify(getRequestedFor(urlPathEqualTo(FEED_PATH))
                .withQueryParam("limit", equalTo("50"))
                .withHeader("x-client-id", equalTo("test-client"))
                .withHeader("x-client-secret", equalTo("test-secret")));
    }

    @Test
    void 한도를_넘으면_Retry_After만큼_기다리라고_알린다() {
        solvedAc.stubFor(get(urlPathEqualTo(FEED_PATH)).willReturn(aResponse()
                .withStatus(429)
                .withHeader("Retry-After", "7")
                .withHeader("X-RateLimit-Remaining", "0")));

        assertThatThrownBy(() -> client.fetchActivityFeed("chulsoo", 50))
                .isInstanceOfSatisfying(SolvedAcRateLimitedException.class, e -> {
                    assertThat(e.getRetryAfter()).isEqualTo(Duration.ofSeconds(7));
                    assertThat(e.retryable()).isTrue();
                });
        assertThat(rateLimitState.remaining()).isZero();
    }

    @Test
    void 없는_아이디면_다시_해도_소용없다고_알린다() {
        solvedAc.stubFor(get(urlPathEqualTo(FEED_PATH)).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.fetchActivityFeed("chulsoo", 50))
                .isInstanceOf(SolvedAcUserNotFoundException.class)
                .extracting(e -> ((SolvedAcException) e).retryable()).isEqualTo(false);
    }

    @Test
    void 자격_증명이_틀리면_설정_문제로_알린다() {
        solvedAc.stubFor(get(urlPathEqualTo(FEED_PATH)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> client.fetchActivityFeed("chulsoo", 50))
                .isInstanceOfSatisfying(SolvedAcRejectedException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(401);
                    assertThat(e.retryable()).isFalse();
                });
    }

    @Test
    void 서버_오류면_잠시_뒤_다시_해볼_만하다고_알린다() {
        solvedAc.stubFor(get(urlPathEqualTo(FEED_PATH)).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client.fetchActivityFeed("chulsoo", 50))
                .isInstanceOf(SolvedAcUnavailableException.class)
                .extracting(e -> ((SolvedAcException) e).retryable()).isEqualTo(true);
    }

    @Test
    void 응답이_읽기_타임아웃보다_늦으면_일시_장애로_본다() {
        solvedAc.stubFor(get(urlPathEqualTo(FEED_PATH)).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(FEED_BODY)
                .withFixedDelay(1_500)));

        long started = System.nanoTime();
        assertThatThrownBy(() -> client.fetchActivityFeed("chulsoo", 50))
                .isInstanceOf(SolvedAcUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1_400));
    }

    @Test
    void Retry_After가_없거나_이상하면_1초로_본다() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        assertThat(SolvedAcClient.retryAfter(headers)).isEqualTo(Duration.ofSeconds(1));
        headers.set("Retry-After", "soon");
        assertThat(SolvedAcClient.retryAfter(headers)).isEqualTo(Duration.ofSeconds(1));
    }
}
