package dev.bojbot.notification;

import java.time.Instant;
import org.springframework.stereotype.Component;

/** 마지막 전송이 성공했는지. 대시보드의 슬랙 상태등이 본다. */
@Component
public class NotifierHealth {

    private volatile Instant lastSuccessAt;
    private volatile Instant lastFailureAt;
    private volatile String lastError;

    public void success(Instant at) {
        lastSuccessAt = at;
    }

    public void failure(Instant at, String error) {
        lastFailureAt = at;
        lastError = error;
    }

    /** 마지막 시도가 실패였으면 false. 아직 시도가 없으면 true. */
    public boolean healthy() {
        if (lastFailureAt == null) {
            return true;
        }
        return lastSuccessAt != null && lastSuccessAt.isAfter(lastFailureAt);
    }

    public String lastError() {
        return lastError;
    }
}
