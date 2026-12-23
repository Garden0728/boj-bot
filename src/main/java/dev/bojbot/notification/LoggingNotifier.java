package dev.bojbot.notification;

import java.time.Instant;
import lombok.extern.slf4j.Slf4j;

/** 슬랙 토큰이 없을 때 쓰는 구현. 보내는 대신 로그로 찍는다. 확인할 곳이 없어서 항상 "안 갔다"고 답한다. */
@Slf4j
public class LoggingNotifier implements Notifier {

    @Override
    public void send(String dedupKey, String text) {
        log.info("[알림 {}] {}", dedupKey, text);
    }

    @Override
    public boolean alreadyDelivered(String dedupKey, Instant since) {
        return false;
    }
}
