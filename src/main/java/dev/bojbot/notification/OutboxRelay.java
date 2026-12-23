package dev.bojbot.notification;

import dev.bojbot.notification.data.entity.OutboxMessage;
import dev.bojbot.notification.data.entity.OutboxStatus;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 아웃박스에서 안 보낸 알림을 오래된 순서로 꺼내 보낸다.
 *
 * 1. 보내기 직전에 SENDING으로 적는다 (커밋)
 * 2. 보낸다. 메시지에 dedupKey 꼬리표를 붙인다
 * 3. SENT로 적는다
 *
 * 2와 3 사이에 죽으면 SENDING이 남는다. 다음에 꺼낼 때 받는 쪽에 그 꼬리표가 있는지 먼저 물어보고,
 * 있으면 다시 보내지 않고 SENT로 바꾼다. 전송 실패(타임아웃 포함)도 실제로는 갔을 수 있어서 SENDING으로 둔다.
 *
 * 하나가 실패하면 그 뒤는 보내지 않는다. 앞의 알림을 뒤의 알림이 앞지르지 않게 하려고.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    static final int BATCH_SIZE = 50;
    private static final EnumSet<OutboxStatus> UNSENT = EnumSet.of(OutboxStatus.PENDING, OutboxStatus.SENDING);

    private final OutboxMessageRepository outboxMessageRepository;
    private final Notifier notifier;
    private final Clock clock;
    private final NotifierHealth notifierHealth;

    /**
     * SENDING으로 남은 알림을 다시 보내기 전에 받는 쪽에 물어볼지. 기본 true.
     * false는 프로세스 종료 실험의 비교군(확인 없이 다시 보내기)에서만 쓴다.
     */
    @org.springframework.beans.factory.annotation.Value("${relay.reconcile:true}")
    private boolean reconcile = true;

    @Scheduled(fixedDelayString = "${relay.fixed-delay:PT1S}")
    public void scheduled() {
        // 전송 실패는 relayBatch가 처리한다. DB가 죽은 경우 등은 다음 주기에 다시 한다.
        relayAll();
    }

    /** 보낼 수 있는 만큼 보내고, 끝낸(보냈거나 이미 가 있던) 개수를 돌려준다. */
    public int relayAll() {
        int total = 0;
        while (true) {
            RelayResult result = relayBatch();
            total += result.done();
            if (result.stopped() || result.done() < BATCH_SIZE) {
                return total;
            }
        }
    }

    RelayResult relayBatch() {
        List<OutboxMessage> unsent = outboxMessageRepository.findByStatusInOrderByIdAsc(UNSENT, Limit.of(BATCH_SIZE));
        int done = 0;
        for (OutboxMessage message : unsent) {
            Instant now = clock.instant();
            if (!message.isDue(now)) {
                return new RelayResult(done, true);
            }
            try {
                if (message.isSending() && reconcile && notifier.alreadyDelivered(message.getDedupKey(), message.getCreatedAt())) {
                    message.markConfirmed(clock.instant());
                    outboxMessageRepository.save(message);
                    log.info("이미 간 알림 확인, 다시 보내지 않음 id={}", message.getId());
                    done++;
                    continue;
                }
                message.markSending();
                outboxMessageRepository.save(message);
                notifier.send(message.getDedupKey(), message.getText());
                notifierHealth.success(clock.instant());
            } catch (RuntimeException e) {
                notifierHealth.failure(clock.instant(), e.getMessage());
                message.markFailed(e.getMessage(), now);
                outboxMessageRepository.save(message);
                log.warn("알림 전송 실패 id={} attempts={} 다음 시도={}", message.getId(), message.getAttempts(),
                        message.getNextAttemptAt());
                return new RelayResult(done, true);
            }
            message.markSent(clock.instant());
            outboxMessageRepository.save(message);
            done++;
        }
        return new RelayResult(done, false);
    }

    record RelayResult(int done, boolean stopped) {
    }
}
