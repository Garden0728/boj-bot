package dev.bojbot.demo;

import dev.bojbot.notification.Notifier;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

/** 데모용 가짜 슬랙 채널. 받은 메시지의 꼬리표를 기억하고, slackDown이면 실패한다. */
@Slf4j
public class DemoSlack implements Notifier {

    private static final int KEEP = 10_000;

    private final DemoFaults faults;
    private final Map<String, Instant> delivered = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Instant> eldest) {
            return size() > KEEP;
        }
    });

    public DemoSlack(DemoFaults faults) {
        this.faults = faults;
    }

    @Override
    public void send(String dedupKey, String text) {
        if (faults.slackDown()) {
            throw new IllegalStateException("데모 슬랙 장애");
        }
        delivered.put(dedupKey, Instant.now());
        log.info("[데모 슬랙] {}", text);
    }

    @Override
    public boolean alreadyDelivered(String dedupKey, Instant since) {
        if (faults.slackDown()) {
            throw new IllegalStateException("데모 슬랙 장애");
        }
        return delivered.containsKey(dedupKey);
    }
}
