package dev.bojbot.notification;

import java.time.Instant;

/**
 * 알림을 밖으로 보내는 쪽. 슬랙, 디스코드, 테스트용 가짜가 구현한다.
 * 보낼 때 dedupKey를 메시지에 꼬리표로 붙이고, 나중에 그 꼬리표로 이미 갔는지 물어볼 수 있어야 한다.
 */
public interface Notifier {

    /** 실패하면 예외를 던진다. 예외가 나도 실제로는 갔을 수 있다(타임아웃 등). */
    void send(String dedupKey, String text);

    /** since 이후에 dedupKey 꼬리표가 붙은 메시지가 이미 갔는지. 보낸 뒤 상태를 못 적고 죽었을 때 쓴다. */
    boolean alreadyDelivered(String dedupKey, Instant since);
}
