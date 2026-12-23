package dev.bojbot.notification.data.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 보내야 할 알림. 풀이 기록과 같은 트랜잭션에서 쓰고, 발송기가 꺼내 보낸다. */
@Getter
@Entity
@Table(name = "outbox_message", indexes = @Index(name = "idx_outbox_status_id", columnList = "status, id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxMessage {

    static final Duration MAX_BACKOFF = Duration.ofMinutes(5);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 같은 알림을 두 번 쓰지 않게 유니크. 풀이 알림은 "solve:이벤트id". */
    @Column(nullable = false, unique = true, length = 100)
    private String dedupKey;

    @Column(nullable = false, length = 1000)
    private String text;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OutboxStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private Instant nextAttemptAt;

    @Column(length = 500)
    private String lastError;

    /** 우리가 이 알림을 만든(풀이를 발견한) 시각. */
    @Column(nullable = false)
    private Instant createdAt;

    /** 원래 사건이 일어난 시각. 풀이 알림이면 solved.ac 피드의 occurredAt. */
    private Instant occurredAt;

    private Instant sentAt;

    public static OutboxMessage pending(String dedupKey, String text, Instant now, Instant occurredAt) {
        OutboxMessage message = new OutboxMessage();
        message.dedupKey = dedupKey;
        message.text = text;
        message.status = OutboxStatus.PENDING;
        message.attempts = 0;
        message.nextAttemptAt = now;
        message.createdAt = now;
        message.occurredAt = occurredAt;
        return message;
    }

    public boolean isDue(Instant now) {
        return !nextAttemptAt.isAfter(now);
    }

    /** 보내기 직전에 적는다. 이 뒤에 죽으면 다음 발송 때 "이미 갔나"부터 확인한다. */
    public void markSending() {
        status = OutboxStatus.SENDING;
    }

    public boolean isSending() {
        return status == OutboxStatus.SENDING;
    }

    /** 확인해 보니 이미 가 있었다. 다시 보내지 않고 끝낸다. */
    public void markConfirmed(Instant now) {
        status = OutboxStatus.SENT;
        sentAt = now;
        lastError = null;
    }

    public void markSent(Instant now) {
        status = OutboxStatus.SENT;
        attempts++;
        sentAt = now;
        lastError = null;
    }

    /** 1초, 2초, 4초... 최대 5분 간격으로 다시 시도한다. 상태는 SENDING 그대로 둔다. 실제로 갔을 수도 있어서. */
    public void markFailed(String error, Instant now) {
        attempts++;
        long seconds = 1L << Math.min(attempts - 1, 20);
        Duration backoff = Duration.ofSeconds(seconds);
        if (backoff.compareTo(MAX_BACKOFF) > 0) {
            backoff = MAX_BACKOFF;
        }
        nextAttemptAt = now.plus(backoff);
        lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }
}
