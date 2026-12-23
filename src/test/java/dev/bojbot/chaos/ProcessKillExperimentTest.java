package dev.bojbot.chaos;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mariadb.MariaDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 진짜 프로세스 종료 장애 테스트.
 *
 * 흉내(예외 던지기)가 아니라, 빌드한 서버 jar를 별도 프로세스로 띄우고 kill -9(SIGKILL)로 죽였다 다시 띄운다.
 * DB, Redis는 Testcontainers, solved.ac와 슬랙은 테스트 JVM의 가짜 서버(FakeServices)라 서버가 죽어도 기록이 남는다.
 * 풀이가 계속 생기는 동안 kills번 죽이고, 끝나면 "생긴 풀이 하나당 슬랙 메시지가 정확히 하나인지"를 센다.
 *
 * 비교군: relay.reconcile=false(SENDING이 남으면 확인 없이 다시 보냄). 같은 seed, 같은 죽이는 시점 분포.
 * 실행: ./gradlew chaosTest   결과: build/experiments/process-kill.txt
 */
@Tag("chaos")
class ProcessKillExperimentTest {

    static final long SEED = 42L;
    static final int MEMBERS = 4;
    static final int SEND_DELAY_MS = 300;
    static final Duration SOLVE_EVERY = Duration.ofMillis(250);
    /**
     * 풀이 수 상한. 시간으로만 만들면 재시작이 느린 머신(CI)에서 풀이가 훨씬 많이 쌓여서,
     * 가짜 슬랙 처리량(초당 약 3건) 때문에 제한 시간 안에 다 못 보낸다. 그건 유실이 아니라 대기열이다.
     */
    static final int MAX_SOLVES = 300;
    static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(300);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    record Result(String name, int kills, int killsDuringSend, int solves, int delivered, int lost, int duplicates,
                  int posts, int historyCalls, double p50, double p99, double max, double seconds) {
    }

    @Test
    void 서버를_kill_9로_죽여도_알림은_빠지지도_겹치지도_않는다() throws Exception {
        int kills = Integer.getInteger("chaos.kills", 20);
        String jar = System.getProperty("bojbot.jar");
        assertThat(jar).as("./gradlew chaosTest로 실행해야 jar 경로가 들어온다").isNotNull();
        assertThat(new File(jar)).exists();

        Result off = run("확인 없이 다시 보냄 (reconcile off)", false, kills, jar);
        Result on = run("보내기 전 슬랙 확인 (지금)", true, kills, jar);

        List<String> report = new ArrayList<>();
        report.add("서버 jar를 별도 프로세스로 띄우고 SIGKILL(kill -9). 멤버 %d명, 풀이 %dms마다 1개, 슬랙 응답 지연 %dms, seed %d"
                .formatted(MEMBERS, SOLVE_EVERY.toMillis(), SEND_DELAY_MS, SEED));
        report.add("%-30s %5s %9s %6s %6s %5s %5s %6s %7s %8s %8s %8s".formatted("방식", "죽임", "전송중죽임", "풀이",
                "알림", "유실", "중복", "보냄", "기록조회", "p50(초)", "p99(초)", "최대(초)"));
        for (Result r : List.of(off, on)) {
            report.add("%-30s %5d %9d %6d %6d %5d %5d %6d %7d %8.1f %8.1f %8.1f".formatted(r.name, r.kills,
                    r.killsDuringSend, r.solves, r.delivered, r.lost, r.duplicates, r.posts, r.historyCalls, r.p50,
                    r.p99, r.max));
        }
        report.add("지연 = 풀이 시각 → 슬랙에 처음 들어간 시각. 서버가 죽어 있던 시간(재시작 약 3초씩)이 포함된다");
        Path out = Path.of("build/experiments/process-kill.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, String.join("\n", report) + "\n");
        report.forEach(System.out::println);

        assertThat(on.lost).isZero();
        assertThat(on.duplicates).isZero();
        assertThat(on.kills).isEqualTo(kills);
    }

    private Result run(String name, boolean reconcile, int kills, String jar) throws Exception {
        Random random = new Random(SEED);
        Instant started = Instant.now();
        try (MariaDBContainer db = new MariaDBContainer(DockerImageName.parse("mariadb:11.4"));
             GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
             FakeServices fake = new FakeServices(SEND_DELAY_MS)) {
            db.start();
            redis.start();
            int port = freePort();
            Path workDir = Files.createTempDirectory("bojbot-chaos"); // 레포의 .env(진짜 슬랙 토큰)를 읽지 않게
            Path logDir = Path.of("build/experiments/chaos-logs");
            Files.createDirectories(logDir);
            List<String> command = List.of(javaBin(), "-jar", jar,
                    "--server.port=" + port,
                    "--spring.profiles.active=chaos",
                    "--spring.datasource.url=" + db.getJdbcUrl(),
                    "--spring.datasource.username=" + db.getUsername(),
                    "--spring.datasource.password=" + db.getPassword(),
                    "--spring.jpa.hibernate.ddl-auto=update",
                    "--spring.data.redis.host=" + redis.getHost(),
                    "--spring.data.redis.port=" + redis.getMappedPort(6379),
                    "--solvedac.base-url=" + fake.baseUrl(),
                    "--solvedac.client-id=chaos", "--solvedac.client-secret=chaos",
                    "--slack.base-url=" + fake.baseUrl() + "/slack",
                    "--slack.bot-token=xoxb-chaos", "--slack.channel-id=C1",
                    "--collector.mode=priority", "--collector.hot-interval=2s", "--collector.cold-interval=3s",
                    "--collector.retry-delay=1s", "--collector.tick=PT0.5S",
                    "--relay.fixed-delay=PT0.2S",
                    "--relay.reconcile=" + reconcile,
                    "--logging.level.root=WARN", "--logging.level.dev.bojbot=INFO");
            String tag = reconcile ? "on" : "off";

            Process app = start(command, workDir, logDir.resolve(tag + "-00.log").toFile(), port);
            for (int m = 0; m < MEMBERS; m++) {
                post(port, "/api/v1/members", "{\"slackUserId\": \"U" + m + "\", \"handle\": \"chaos" + m + "\"}");
            }
            // 처음 확인은 시작 지점만 잡는다(과거 풀이는 알림 안 함). 모두 한 번씩 확인된 뒤부터 풀이를 만든다.
            waitUntil(Duration.ofSeconds(60), () -> {
                for (int m = 0; m < MEMBERS; m++) {
                    if (fake.feedCallsOf("chaos" + m) < 1) {
                        return false;
                    }
                }
                return true;
            });
            Thread.sleep(1000);

            AtomicBoolean generating = new AtomicBoolean(true);
            Random solveRandom = new Random(SEED + 1);
            Thread generator = Thread.ofPlatform().start(() -> {
                int problem = 1000;
                while (generating.get() && problem < 1000 + MAX_SOLVES) {
                    fake.solve("chaos" + solveRandom.nextInt(MEMBERS), problem++);
                    try {
                        Thread.sleep(SOLVE_EVERY.toMillis());
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });

            int killsDuringSend = 0;
            for (int k = 1; k <= kills; k++) {
                Thread.sleep(1500 + random.nextInt(2500)); // 살아 있는 시간 1.5~4초
                if (fake.inFlightSends.get() > 0) {
                    killsDuringSend++;
                }
                app.destroyForcibly(); // SIGKILL. 종료 훅, 트랜잭션 정리 없이 바로 죽는다
                app.waitFor();
                app = start(command, workDir, logDir.resolve("%s-%02d.log".formatted(tag, k)).toFile(), port);
            }
            generating.set(false);
            generator.join();

            List<FakeServices.Event> events = fake.events();
            Set<String> expected = new HashSet<>();
            events.forEach(e -> expected.add("solve:" + e.id()));
            try {
                waitUntil(DRAIN_TIMEOUT, () -> {
                    Set<String> got = new HashSet<>();
                    fake.posts().forEach(p -> got.add(p.dedupKey()));
                    return got.containsAll(expected);
                });
            } catch (IllegalStateException e) {
                System.out.println(name + ": " + DRAIN_TIMEOUT + " 안에 다 오지 않음. 못 온 것은 유실로 센다");
            }
            Thread.sleep(2000); // 늦게 오는 중복까지 본다
            app.destroyForcibly();
            app.waitFor();

            List<FakeServices.Post> posts = fake.posts();
            Map<String, Instant> first = new HashMap<>();
            Map<String, Integer> count = new HashMap<>();
            for (FakeServices.Post p : posts) {
                first.putIfAbsent(p.dedupKey(), p.receivedAt());
                count.merge(p.dedupKey(), 1, Integer::sum);
            }
            int delivered = 0;
            List<Double> delays = new ArrayList<>();
            for (FakeServices.Event e : events) {
                Instant at = first.get("solve:" + e.id());
                if (at != null) {
                    delivered++;
                    delays.add(Duration.between(e.occurredAt(), at).toMillis() / 1000.0);
                }
            }
            int duplicates = count.values().stream().mapToInt(c -> c - 1).sum();
            delays.sort(Double::compare);
            return new Result(name, kills, killsDuringSend, events.size(), delivered, events.size() - delivered,
                    duplicates, posts.size(), fake.historyCalls.get(), pct(delays, 0.50), pct(delays, 0.99),
                    delays.isEmpty() ? 0 : delays.getLast(), Duration.between(started, Instant.now()).toSeconds());
        }
    }

    private Process start(List<String> command, Path workDir, File log, int port) throws Exception {
        Process p = new ProcessBuilder(command).directory(workDir.toFile()).redirectErrorStream(true)
                .redirectOutput(log).start();
        waitUntil(Duration.ofSeconds(90), () -> {
            if (!p.isAlive()) {
                throw new IllegalStateException("서버가 뜨다가 죽음. 로그: " + log);
            }
            try {
                return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/members"))
                        .timeout(Duration.ofSeconds(1)).GET().build(), HttpResponse.BodyHandlers.discarding())
                        .statusCode() == 200;
            } catch (IOException e) {
                return false;
            }
        });
        return p;
    }

    private void post(int port, String path, String json) throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
    }

    interface Check {
        boolean ok() throws Exception;
    }

    private static void waitUntil(Duration timeout, Check check) throws Exception {
        Instant end = Instant.now().plus(timeout);
        while (Instant.now().isBefore(end)) {
            if (check.ok()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new IllegalStateException(timeout + " 안에 조건을 만족하지 못함");
    }

    private static double pct(List<Double> sorted, double p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        return sorted.get((int) Math.ceil(p * sorted.size()) - 1);
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static String javaBin() {
        return ProcessHandle.current().info().command().orElse("java");
    }
}
