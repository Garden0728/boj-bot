package dev.bojbot.support;

import dev.bojbot.notification.Notifier;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 가짜 슬랙 채널. 받은 메시지와 꼬리표(dedupKey)를 기억하고, 채널 기록 조회(alreadyDelivered)에 답한다.
 * failNext로 다음 전송을 실패시킬 수 있다.
 */
public class FakeNotifier implements Notifier {

    private final List<String> delivered = new ArrayList<>();
    private final Set<String> deliveredKeys = new HashSet<>();
    private final Deque<RuntimeException> failures = new ArrayDeque<>();
    private int attempts;
    private int historyLookups;

    @Override
    public synchronized void send(String dedupKey, String text) {
        attempts++;
        RuntimeException failure = failures.poll();
        if (failure != null) {
            throw failure;
        }
        delivered.add(text);
        deliveredKeys.add(dedupKey);
    }

    @Override
    public synchronized boolean alreadyDelivered(String dedupKey, Instant since) {
        historyLookups++;
        return deliveredKeys.contains(dedupKey);
    }

    public synchronized void failNext(int times) {
        for (int i = 0; i < times; i++) {
            failures.add(new IllegalStateException("슬랙 전송 실패 (테스트)"));
        }
    }

    public synchronized List<String> delivered() {
        return List.copyOf(delivered);
    }

    public synchronized int attempts() {
        return attempts;
    }

    public synchronized int historyLookups() {
        return historyLookups;
    }

    public synchronized void reset() {
        delivered.clear();
        deliveredKeys.clear();
        failures.clear();
        attempts = 0;
        historyLookups = 0;
    }
}
