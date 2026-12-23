package dev.bojbot.solvedac.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ActivityFeed(List<ActivityEvent> events, String nextCursor) {

    public ActivityFeed {
        events = events == null ? List.of() : List.copyOf(events);
    }

    /** 풀이 이벤트만, 오래된 것부터. id는 시간 순서와 맞지 않아서 시각으로 정렬하고, 같은 시각이면 id로. */
    public List<ActivityEvent> solvedEventsOldestFirst() {
        return events.stream()
                .filter(ActivityEvent::isSolved)
                .sorted(java.util.Comparator.comparing(ActivityEvent::occurredAtInstant)
                        .thenComparingLong(ActivityEvent::id))
                .toList();
    }

    /** 피드에서 가장 이른 이벤트 시각. 비어 있으면 빈 값. */
    public java.util.Optional<java.time.Instant> oldestOccurredAt() {
        return events.stream().map(ActivityEvent::occurredAtInstant).min(java.util.Comparator.naturalOrder());
    }

    /** 피드에서 가장 늦은 이벤트 시각. 비어 있으면 빈 값. */
    public java.util.Optional<java.time.Instant> newestOccurredAt() {
        return events.stream().map(ActivityEvent::occurredAtInstant).max(java.util.Comparator.naturalOrder());
    }
}
