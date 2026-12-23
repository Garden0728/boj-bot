package dev.bojbot.member.data.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "member")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String slackUserId;

    @Column(nullable = false, unique = true, length = 64)
    private String handle;

    /**
     * 여기까지 본 solved.ac 이벤트의 시각(occurredAt). null이면 아직 한 번도 수집하지 않았다.
     * 이벤트 id는 시간 순서와 맞지 않아서(실제 피드에서 확인) 커서로 쓰지 않는다.
     */
    private Instant lastSeenAt;

    /**
     * 밀린 피드를 한 바퀴에 다 못 읽었을 때, 다음 바퀴에 이어서 읽을 solved.ac 페이지 표시(nextCursor).
     * null이면 밀린 게 없다. 이게 있는 동안 lastSeenAt은 옮기지 않는다.
     */
    @Column(length = 64)
    private String backfillCursor;

    /** 이어 읽는 동안 본 이벤트 중 가장 늦은 시각. 다 읽으면 lastSeenAt을 여기로 옮긴다. */
    private Instant backfillNewestAt;

    /** 마지막으로 푼 시각(solved.ac occurredAt). 시간 지역성: 최근에 푼 사람을 더 자주 확인한다. */
    private Instant lastSolvedAt;

    /** 다음에 확인할 시각. 우선순위 수집기가 쓴다. */
    private Instant nextCheckAt;

    @Column(nullable = false)
    private Instant createdAt;

    public Member(String slackUserId, String handle, Instant createdAt) {
        this.slackUserId = slackUserId;
        this.handle = handle;
        this.createdAt = createdAt;
    }

    public boolean neverCollected() {
        return lastSeenAt == null;
    }

    public boolean backfilling() {
        return backfillCursor != null;
    }

    /** 이번 바퀴에 다 못 읽었다. 어디까지 읽었는지 남기고 lastSeenAt은 그대로 둔다. */
    public void continueBackfill(String cursor, Instant newestSeen) {
        backfillCursor = cursor;
        if (newestSeen != null && (backfillNewestAt == null || newestSeen.isAfter(backfillNewestAt))) {
            backfillNewestAt = newestSeen;
        }
    }

    /** lastSeenAt까지 다 읽었다. 그동안 본 가장 늦은 시각으로 커서를 옮긴다. */
    public void finishBackfill(Instant newestSeen) {
        if (newestSeen != null) {
            advanceCursor(newestSeen);
        }
        if (backfillNewestAt != null) {
            advanceCursor(backfillNewestAt);
        }
        backfillCursor = null;
        backfillNewestAt = null;
    }

    public void solvedAt(Instant occurredAt) {
        if (lastSolvedAt == null || occurredAt.isAfter(lastSolvedAt)) {
            lastSolvedAt = occurredAt;
        }
    }

    public void scheduleNextCheck(Instant at) {
        nextCheckAt = at;
    }

    public void advanceCursor(Instant occurredAt) {
        if (lastSeenAt == null || occurredAt.isAfter(lastSeenAt)) {
            lastSeenAt = occurredAt;
        }
    }
}
