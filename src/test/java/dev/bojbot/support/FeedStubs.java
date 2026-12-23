package dev.bojbot.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.Arrays;
import java.util.stream.Collectors;

/** 가짜 solved.ac 피드 응답 만들기. */
public final class FeedStubs {

    private FeedStubs() {
    }

    public record Solve(long eventId, int problemId, int level, String title) {
    }

    public static Solve solve(long eventId, int problemId, int level, String title) {
        return new Solve(eventId, problemId, level, title);
    }

    public static void stubFeed(WireMockServer solvedAc, String handle, Solve... solves) {
        solvedAc.stubFor(get(urlPathEqualTo("/api/v4/users/" + handle + "/activity/feed"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(feedJson(solves))));
    }

    public static void stubStatus(WireMockServer solvedAc, String handle, int status) {
        solvedAc.stubFor(get(urlPathEqualTo("/api/v4/users/" + handle + "/activity/feed"))
                .willReturn(aResponse().withStatus(status)));
    }

    /** 테스트에서는 이벤트 id가 클수록 늦게 푼 것으로 둔다(id 1당 1분). */
    public static String occurredAt(long eventId) {
        return java.time.OffsetDateTime.parse("2026-12-22T10:00:00+09:00").plusMinutes(eventId).toString();
    }

    public static String feedJson(Solve... solves) {
        String events = Arrays.stream(solves)
                .sorted((a, b) -> Long.compare(b.eventId(), a.eventId()))
                .map(s -> """
                        {"id": %d, "type": "solved", "occurredAt": "%s",
                         "problem": {"problemId": %d, "level": %d,
                                     "titles": [{"language": "ko", "title": "%s", "isOriginal": true}]}}
                        """.formatted(s.eventId(), occurredAt(s.eventId()), s.problemId(), s.level(), s.title()))
                .collect(Collectors.joining(","));
        return "{\"events\": [" + events + "], \"nextCursor\": null}";
    }
}
