package dev.bojbot.chaos;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 서버 프로세스 밖(테스트 JVM)에 띄우는 가짜 solved.ac와 가짜 슬랙. 서버를 죽였다 살려도 이쪽 기록은 남는다.
 *
 * solved.ac: GET /api/v4/users/{handle}/activity/feed?limit&before. 진짜처럼 최신순, nextCursor "시각ms_id", before로 다음 장.
 * 슬랙: POST /chat.postMessage는 메시지를 먼저 기록하고 sendDelayMs 뒤에 응답한다. 그 사이에 서버가 죽으면
 *   "슬랙엔 갔는데 서버는 모르는" 상태가 된다(진짜 네트워크 지연과 같은 상황).
 *   GET /conversations.history는 oldest 이후 메시지를 최신순으로, metadata(dedup_key)와 함께 준다.
 */
final class FakeServices implements AutoCloseable {

    record Event(long id, String handle, Instant occurredAt, int problemId) {
    }

    record Post(String dedupKey, Instant receivedAt, String ts) {
    }

    private static final Pattern DEDUP = Pattern.compile("\"dedup_key\"\\s*:\\s*\"([^\"]+)\"");

    private final HttpServer server;
    private final int sendDelayMs;
    private final List<Event> events = new ArrayList<>();
    private final List<Post> posts = new ArrayList<>();
    private final AtomicLong nextId = new AtomicLong(5_000_000);
    private final AtomicLong tsSeq = new AtomicLong();
    final AtomicInteger inFlightSends = new AtomicInteger();
    final AtomicInteger historyCalls = new AtomicInteger();
    final AtomicInteger feedCalls = new AtomicInteger();
    private final Map<String, AtomicInteger> feedCallsByHandle = new HashMap<>();

    FakeServices(int sendDelayMs) throws IOException {
        this.sendDelayMs = sendDelayMs;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newFixedThreadPool(16));
        server.createContext("/api/v4/users/", this::feed);
        server.createContext("/slack/chat.postMessage", this::postMessage);
        server.createContext("/slack/conversations.history", this::history);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    synchronized Event solve(String handle, int problemId) {
        Event e = new Event(nextId.getAndIncrement(), handle, Instant.now().truncatedTo(ChronoUnit.MILLIS), problemId);
        events.add(e);
        return e;
    }

    synchronized List<Event> events() {
        return List.copyOf(events);
    }

    synchronized List<Post> posts() {
        return List.copyOf(posts);
    }

    synchronized int feedCallsOf(String handle) {
        AtomicInteger c = feedCallsByHandle.get(handle);
        return c == null ? 0 : c.get();
    }

    private void feed(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath(); // /api/v4/users/{h}/activity/feed
        String handle = path.split("/")[4];
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        int limit = Integer.parseInt(q.getOrDefault("limit", "100"));
        String before = q.get("before");
        List<Event> page;
        boolean more;
        synchronized (this) {
            feedCalls.incrementAndGet();
            feedCallsByHandle.computeIfAbsent(handle, k -> new AtomicInteger()).incrementAndGet();
            List<Event> mine = events.stream().filter(e -> e.handle.equals(handle))
                    .sorted(Comparator.comparing(Event::occurredAt).thenComparing(Event::id).reversed())
                    .filter(e -> before == null || olderThan(e, before))
                    .toList();
            page = mine.subList(0, Math.min(limit, mine.size()));
            more = mine.size() > limit;
        }
        StringBuilder sb = new StringBuilder("{\"events\": [");
        for (int i = 0; i < page.size(); i++) {
            Event e = page.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("""
                    {"id": %d, "type": "solved", "occurredAt": "%s",
                     "problem": {"problemId": %d, "level": 5, "titles": [{"language": "ko", "title": "문제 %d", "isOriginal": true}]}}
                    """.formatted(e.id, e.occurredAt, e.problemId, e.problemId));
        }
        Event last = page.isEmpty() ? null : page.getLast();
        sb.append("], \"nextCursor\": ").append(more && last != null
                ? "\"" + last.occurredAt.toEpochMilli() + "_" + last.id + "\"" : "null").append('}');
        respond(ex, 200, sb.toString());
    }

    private static boolean olderThan(Event e, String cursor) {
        String[] p = cursor.split("_");
        long ms = Long.parseLong(p[0]);
        long id = Long.parseLong(p[1]);
        long em = e.occurredAt.toEpochMilli();
        return em < ms || (em == ms && e.id < id);
    }

    private void postMessage(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Matcher m = DEDUP.matcher(body);
        String key = m.find() ? m.group(1) : null;
        String ts;
        inFlightSends.incrementAndGet();
        try {
            synchronized (this) {
                ts = Instant.now().getEpochSecond() + "." + String.format("%06d", tsSeq.incrementAndGet() % 1_000_000);
                posts.add(new Post(key, Instant.now(), ts));
            }
            // 슬랙에는 이미 들어갔다. 응답이 오는 동안 서버가 죽으면 서버는 보냈는지 모른다.
            sleep(sendDelayMs);
            respond(ex, 200, "{\"ok\": true, \"channel\": \"C1\", \"ts\": \"" + ts + "\"}");
        } finally {
            inFlightSends.decrementAndGet();
        }
    }

    private void history(HttpExchange ex) throws IOException {
        historyCalls.incrementAndGet();
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        double oldest = Double.parseDouble(q.getOrDefault("oldest", "0"));
        int limit = Integer.parseInt(q.getOrDefault("limit", "100"));
        int offset = q.containsKey("cursor") ? Integer.parseInt(q.get("cursor")) : 0;
        List<Post> mine;
        synchronized (this) {
            mine = new ArrayList<>(posts.stream().filter(p -> Double.parseDouble(p.ts) >= oldest).toList());
        }
        java.util.Collections.reverse(mine);
        List<Post> page = mine.subList(Math.min(offset, mine.size()), Math.min(offset + limit, mine.size()));
        StringBuilder sb = new StringBuilder("{\"ok\": true, \"messages\": [");
        for (int i = 0; i < page.size(); i++) {
            Post p = page.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"ts\": \"").append(p.ts).append("\", \"metadata\": {\"event_type\": \"boj_bot_notification\", ")
                    .append("\"event_payload\": {\"dedup_key\": \"").append(p.dedupKey).append("\"}}}");
        }
        boolean more = offset + limit < mine.size();
        sb.append("], \"response_metadata\": {\"next_cursor\": \"").append(more ? String.valueOf(offset + limit) : "")
                .append("\"}}");
        respond(ex, 200, sb.toString());
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> q = new HashMap<>();
        if (raw == null) {
            return q;
        }
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                q.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                        URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return q;
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        try {
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
        } catch (IOException ignored) {
            // 서버(클라이언트)가 죽어서 연결이 끊겼다.
        } finally {
            ex.close();
        }
    }

    private static void sleep(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
