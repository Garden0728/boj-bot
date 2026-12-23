package dev.bojbot.notification.data.entity;

public enum OutboxStatus {
    /** 아직 한 번도 보내려 하지 않았다. */
    PENDING,
    /** 보내기 시작했다. 실제로 갔는지 모른다. 다음에 꺼낼 때 먼저 확인한다. */
    SENDING,
    SENT
}
