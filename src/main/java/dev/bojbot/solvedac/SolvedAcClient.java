package dev.bojbot.solvedac;

import dev.bojbot.solvedac.dto.ActivityFeed;
import dev.bojbot.solvedac.exception.SolvedAcRateLimitedException;
import dev.bojbot.solvedac.exception.SolvedAcRejectedException;
import dev.bojbot.solvedac.exception.SolvedAcUnavailableException;
import dev.bojbot.solvedac.exception.SolvedAcUserNotFoundException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * solved.ac v4 API 클라이언트.
 * 실패를 "기다리면 되는 것(429)", "다시 해볼 만한 것(5xx, 타임아웃)", "다시 해도 소용없는 것(404, 그 밖의 4xx)"으로 나눠서 던진다.
 * 재시도와 백오프는 부르는 쪽(수집기)이 정한다.
 */
@Slf4j
@Component
public class SolvedAcClient {

    static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(1);

    private final RestClient restClient;
    private final RateLimitState rateLimitState;
    private final SolvedAcCallStats callStats;

    public SolvedAcClient(SolvedAcProperties properties, RateLimitState rateLimitState, SolvedAcCallStats callStats) {
        // 평문 http(테스트의 WireMock)에서 h2c 업그레이드가 큰 응답을 끊는 걸 피하려고 HTTP/1.1로 고정한다.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());

        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader("x-client-id", properties.clientId())
                .defaultHeader("x-client-secret", properties.clientSecret())
                .build();
        this.rateLimitState = rateLimitState;
        this.callStats = callStats;
    }

    /** 사용자의 활동 피드를 최신순으로 가져온다. */
    public ActivityFeed fetchActivityFeed(String handle, int limit) {
        return fetchActivityFeed(handle, limit, null);
    }

    /**
     * before가 있으면 그보다 오래된 쪽(다음 페이지)을 가져온다. before에는 앞 응답의 nextCursor를 그대로 넣는다.
     * 2026-12-22 진짜 solved.ac에서 확인: nextCursor는 "시각(ms)_id" 모양, 페이지 사이 겹침 없음, 끝이면 null.
     */
    public ActivityFeed fetchActivityFeed(String handle, int limit, String before) {
        return fetchActivityFeed(handle, limit, before, null);
    }

    /**
     * userAccessToken이 있으면 사용자 토큰으로 부른다. 문서상 사용자 토큰 요청은 앱 공유 버킷의 200배 버킷과
     * 사용자별 버킷(600, 초당 2)을 쓴다. 토큰이 무효면 SolvedAcUserTokenInvalidException.
     */
    public ActivityFeed fetchActivityFeed(String handle, int limit, String before, String userAccessToken) {
        try {
            return restClient.get()
                    .uri(uri -> {
                        uri.path("/api/v4/users/{handle}/activity/feed").queryParam("limit", limit);
                        if (before != null) {
                            uri.queryParam("before", before);
                        }
                        return uri.build(handle);
                    })
                    .headers(h -> {
                        if (userAccessToken != null) {
                            h.setBearerAuth(userAccessToken);
                        }
                    })
                    .exchange((request, response) -> {
                        rateLimitState.update(response.getHeaders());
                        int status = response.getStatusCode().value();
                        if (status == 429) {
                            callStats.record(SolvedAcCallStats.Outcome.RATE_LIMITED);
                            throw new SolvedAcRateLimitedException(retryAfter(response.getHeaders()));
                        }
                        if (status == 404) {
                            callStats.record(SolvedAcCallStats.Outcome.NOT_FOUND);
                            throw new SolvedAcUserNotFoundException(handle);
                        }
                        if (status >= 500) {
                            callStats.record(SolvedAcCallStats.Outcome.SERVER_ERROR);
                            throw new SolvedAcUnavailableException("solved.ac 응답 " + status);
                        }
                        if (status == 401 && userAccessToken != null) {
                            callStats.record(SolvedAcCallStats.Outcome.REJECTED);
                            throw new dev.bojbot.solvedac.exception.SolvedAcUserTokenInvalidException(handle);
                        }
                        if (status >= 400) {
                            callStats.record(SolvedAcCallStats.Outcome.REJECTED);
                            throw new SolvedAcRejectedException(status);
                        }
                        ActivityFeed feed = response.bodyTo(ActivityFeed.class);
                        if (feed == null) {
                            callStats.record(SolvedAcCallStats.Outcome.SERVER_ERROR);
                            throw new SolvedAcUnavailableException("solved.ac 응답 본문이 비어 있음");
                        }
                        callStats.record(SolvedAcCallStats.Outcome.OK);
                        return feed;
                    });
        } catch (ResourceAccessException e) {
            // 연결 실패, 읽기 타임아웃
            callStats.record(SolvedAcCallStats.Outcome.SERVER_ERROR);
            throw new SolvedAcUnavailableException("solved.ac 연결 실패: " + e.getMessage(), e);
        }
    }

    static Duration retryAfter(HttpHeaders headers) {
        String value = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null || value.isBlank()) {
            return DEFAULT_RETRY_AFTER;
        }
        try {
            return Duration.ofSeconds(Math.max(0, Long.parseLong(value.trim())));
        } catch (NumberFormatException ignored) {
            // HTTP 날짜 형식일 수도 있다
        }
        try {
            ZonedDateTime at = ZonedDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME);
            Duration wait = Duration.between(ZonedDateTime.now(at.getZone()), at);
            return wait.isNegative() ? Duration.ZERO : wait;
        } catch (DateTimeParseException e) {
            log.warn("Retry-After 값을 읽지 못함: {}", value);
            return DEFAULT_RETRY_AFTER;
        }
    }
}
