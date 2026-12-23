package dev.bojbot.notification.slack;

import dev.bojbot.notification.Notifier;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * 진짜 슬랙으로 보낸다.
 * 보낼 때 message metadata에 dedupKey를 꼬리표로 붙이고, alreadyDelivered는 채널 기록에서 그 꼬리표를 찾는다.
 * 2026-12-22 진짜 슬랙 측정: 보낸 메시지의 꼬리표가 첫 기록 조회(약 0.27초)에서 5번 모두 보였다.
 */
@Slf4j
public class SlackNotifier implements Notifier {

    static final String EVENT_TYPE = "boj_bot_notification";
    /** 보낸 시각보다 조금 앞부터 찾는다. 우리 시계와 슬랙 시계가 조금 다를 수 있어서. */
    static final Duration CLOCK_SKEW = Duration.ofMinutes(1);
    static final int HISTORY_PAGE_SIZE = 200;
    static final int HISTORY_MAX_PAGES = 5;

    private final RestClient restClient;
    private final String channelId;

    public SlackNotifier(SlackProperties properties) {
        // 평문 http(테스트의 WireMock)에서 h2c 업그레이드가 POST 본문을 끊는 걸 피하려고 HTTP/1.1로 고정한다.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.timeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.timeout());
        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader("Authorization", "Bearer " + properties.botToken())
                .build();
        this.channelId = properties.channelId();
    }

    @Override
    public void send(String dedupKey, String text) {
        Map<String, Object> body = Map.of(
                "channel", channelId,
                "text", text,
                "unfurl_links", false,
                "metadata", Map.of("event_type", EVENT_TYPE, "event_payload", Map.of("dedup_key", dedupKey)));
        SlackResponse response = call(() -> restClient.post()
                .uri("/chat.postMessage")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(SlackResponse.class));
        ensureOk("chat.postMessage", response);
    }

    @Override
    public boolean alreadyDelivered(String dedupKey, Instant since) {
        String oldest = String.valueOf(since.minus(CLOCK_SKEW).getEpochSecond());
        String cursor = null;
        for (int page = 0; page < HISTORY_MAX_PAGES; page++) {
            String pageCursor = cursor;
            SlackResponse response = call(() -> restClient.get()
                    .uri(uri -> {
                        uri.path("/conversations.history")
                                .queryParam("channel", channelId)
                                .queryParam("oldest", oldest)
                                .queryParam("limit", HISTORY_PAGE_SIZE)
                                .queryParam("include_all_metadata", true);
                        if (pageCursor != null) {
                            uri.queryParam("cursor", pageCursor);
                        }
                        return uri.build();
                    })
                    .retrieve()
                    .body(SlackResponse.class));
            ensureOk("conversations.history", response);
            if (response.messages() != null && response.messages().stream().anyMatch(m -> m.hasDedupKey(dedupKey))) {
                return true;
            }
            cursor = response.response_metadata() == null ? null : response.response_metadata().next_cursor();
            if (cursor == null || cursor.isBlank()) {
                return false;
            }
        }
        // 기록이 너무 많아 끝까지 못 봤다. 모른다고 하고 다시 보내면 중복이 생길 수 있어서 실패로 둔다.
        throw new SlackApiException("conversations.history: " + HISTORY_MAX_PAGES + "페이지 안에서 판단하지 못함");
    }

    private static SlackResponse call(java.util.function.Supplier<SlackResponse> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw new SlackApiException("슬랙 연결 실패: " + e.getMessage(), e);
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            String retryAfter = e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("Retry-After");
            throw new SlackApiException("슬랙 HTTP " + e.getStatusCode().value()
                    + (retryAfter != null ? ", Retry-After " + retryAfter : ""), e);
        }
    }

    private static void ensureOk(String method, SlackResponse response) {
        if (response == null || !response.ok()) {
            throw new SlackApiException(method + " 실패: " + (response == null ? "응답 없음" : response.error()));
        }
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record SlackResponse(boolean ok, String error, List<Message> messages, ResponseMetadata response_metadata) {
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record ResponseMetadata(String next_cursor) {
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record Message(String ts, Metadata metadata) {
        boolean hasDedupKey(String dedupKey) {
            return metadata != null && EVENT_TYPE.equals(metadata.event_type()) && metadata.event_payload() != null
                    && dedupKey.equals(metadata.event_payload().get("dedup_key"));
        }
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record Metadata(String event_type, Map<String, Object> event_payload) {
    }
}
