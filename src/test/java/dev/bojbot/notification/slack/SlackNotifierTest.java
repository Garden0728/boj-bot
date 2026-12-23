package dev.bojbot.notification.slack;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class SlackNotifierTest {

    @RegisterExtension
    static WireMockExtension slack = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private SlackNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new SlackNotifier(new SlackProperties(slack.baseUrl(), "xoxb-test", "C123", Duration.ofMillis(500)));
    }

    @Test
    void 보낼_때_채널과_꼬리표를_붙이고_토큰으로_인증한다() {
        slack.stubFor(post(urlPathEqualTo("/chat.postMessage")).willReturn(okJson("{\"ok\": true, \"ts\": \"1.0\"}")));

        notifier.send("solve:42", "철수 님이 1000번 해결");

        slack.verify(postRequestedFor(urlPathEqualTo("/chat.postMessage"))
                .withHeader("Authorization", equalTo("Bearer xoxb-test"))
                .withRequestBody(equalToJson("""
                        {"channel": "C123", "text": "철수 님이 1000번 해결",
                         "metadata": {"event_type": "boj_bot_notification", "event_payload": {"dedup_key": "solve:42"}}}
                        """, true, true)));
    }

    @Test
    void HTTP_200이어도_ok가_false면_실패다() {
        slack.stubFor(post(urlPathEqualTo("/chat.postMessage"))
                .willReturn(okJson("{\"ok\": false, \"error\": \"not_in_channel\"}")));

        assertThatThrownBy(() -> notifier.send("solve:42", "x"))
                .isInstanceOf(SlackApiException.class)
                .hasMessageContaining("not_in_channel");
    }

    @Test
    void 한도_초과_429는_Retry_After와_함께_실패한다() {
        slack.stubFor(post(urlPathEqualTo("/chat.postMessage"))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "3")));

        assertThatThrownBy(() -> notifier.send("solve:42", "x"))
                .isInstanceOf(SlackApiException.class)
                .hasMessageContaining("429")
                .hasMessageContaining("Retry-After 3");
    }

    @Test
    void 채널_기록에서_꼬리표를_찾는다() {
        slack.stubFor(get(urlPathEqualTo("/conversations.history")).willReturn(okJson("""
                {"ok": true, "messages": [
                  {"ts": "2.0", "metadata": {"event_type": "boj_bot_notification", "event_payload": {"dedup_key": "solve:7"}}},
                  {"ts": "1.0"}
                ], "response_metadata": {"next_cursor": ""}}
                """)));

        assertThat(notifier.alreadyDelivered("solve:7", Instant.parse("2026-12-22T10:00:00Z"))).isTrue();
        assertThat(notifier.alreadyDelivered("solve:8", Instant.parse("2026-12-22T10:00:00Z"))).isFalse();
        slack.verify(com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/conversations.history"))
                .withQueryParam("channel", equalTo("C123"))
                .withQueryParam("include_all_metadata", equalTo("true"))
                .withQueryParam("oldest", equalTo(String.valueOf(Instant.parse("2026-12-22T09:59:00Z").getEpochSecond()))));
    }

    @Test
    void 기록이_여러_페이지면_다음_페이지까지_본다() {
        slack.stubFor(get(urlPathEqualTo("/conversations.history")).withQueryParam("cursor", equalTo("next1"))
                .willReturn(okJson("""
                        {"ok": true, "messages": [
                          {"ts": "1.0", "metadata": {"event_type": "boj_bot_notification", "event_payload": {"dedup_key": "solve:1"}}}
                        ], "response_metadata": {"next_cursor": ""}}
                        """)));
        slack.stubFor(get(urlPathEqualTo("/conversations.history")).atPriority(10)
                .willReturn(okJson("""
                        {"ok": true, "messages": [{"ts": "3.0"}], "response_metadata": {"next_cursor": "next1"}}
                        """)));

        assertThat(notifier.alreadyDelivered("solve:1", Instant.parse("2026-12-22T10:00:00Z"))).isTrue();
    }
}
