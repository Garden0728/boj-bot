package dev.bojbot.experiment;

import static org.assertj.core.api.Assertions.assertThat;

import dev.bojbot.collect.CheckPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 수집 방식별 발견 지연 시뮬레이션 (DB, 네트워크 없음). 실제 CheckPolicy 클래스를 그대로 쓴다.
 *
 * 풀이 발생 모델(가정): 다음 풀이까지 간격이 20% 확률로 "몰림"(지수분포, 평균 20분), 80% 확률로 "쉼"(로그정규, 중앙값 18시간).
 * 2026-12-22 공개 피드 측정(docs/records 8번)의 간격 분포에 맞춘 값이다: 30분 이하 11.6~15.7%, 1일 이하 65~81%.
 * 시뮬레이션이 만든 간격의 같은 비율도 같이 출력해서 맞는지 확인한다.
 *
 * 지연 = 풀이 시각 → 그 사람을 처음 확인한 시각. solved.ac 반영 시간과 슬랙 전송(약 0.9초)은 뺐다.
 * 앱 공유 버킷: 우리 쪽 한도 1.8개/초, 처음 60개 (AppBucketLimiter와 같은 값). 사용자 토큰은 사용자별 버킷이라 이 시뮬레이션 범위에선 막히지 않는다.
 */
class LatencySimulationExperimentTest {

    static final long SEED = 42L;
    static final Duration SIM = Duration.ofDays(7);
    static final double BURST_P = 0.2;
    static final double BURST_MEAN_S = 20 * 60;
    static final double REST_MEDIAN_S = 18 * 3600;
    static final double REST_SIGMA = 1.0;
    static final double APP_RATE = 1.8;
    static final double APP_CAP = 60;

    record Result(String name, int members, int solves, double p50, double p99, double max, double callsPerMemberHour) {
    }

    @Test
    void 수집_방식별_발견_지연() throws IOException {
        List<String> report = new ArrayList<>();
        report.add("7일, seed %d, 간격 모델: %.0f%% 몰림(평균 %.0f분) + %.0f%% 쉼(중앙값 %.0f시간)".formatted(
                SEED, BURST_P * 100, BURST_MEAN_S / 60, (1 - BURST_P) * 100, REST_MEDIAN_S / 3600));
        report.add(gapCheck());
        report.add("%-34s %6s %7s %8s %8s %8s %12s".formatted("방식", "멤버", "풀이", "p50(초)", "p99(초)", "최대(초)", "호출/멤버/시간"));
        CheckPolicy hotCold = new CheckPolicy(Duration.ofSeconds(10), Duration.ofSeconds(40), Duration.ofMinutes(30));
        CheckPolicy fixed10 = new CheckPolicy(Duration.ofSeconds(10), Duration.ofSeconds(10), Duration.ZERO);
        CheckPolicy fixed60 = new CheckPolicy(Duration.ofSeconds(60), Duration.ofSeconds(60), Duration.ZERO);
        CheckPolicy fixed40 = new CheckPolicy(Duration.ofSeconds(40), Duration.ofSeconds(40), Duration.ZERO);
        List<Result> results = new ArrayList<>();
        for (int n : new int[] {50, 500}) {
            results.add(run("지금: 고정 60초, 앱 버킷", n, fixed60, true));
            results.add(run("A만: 10초/40초, 앱 버킷", n, hotCold, true));
            results.add(run("B: 사용자 토큰, 고정 10초", n, fixed10, false));
            results.add(run("B: 사용자 토큰, 고정 40초 (A 효과 비교용)", n, fixed40, false));
            results.add(run("B+A: 사용자 토큰, 10초/40초", n, hotCold, false));
        }
        for (Result r : results) {
            report.add("%-34s %6d %7d %8.1f %8.1f %8.1f %12.1f".formatted(r.name, r.members, r.solves, r.p50, r.p99, r.max,
                    r.callsPerMemberHour));
        }
        Path out = Path.of("build/experiments/latency-simulation.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, String.join("\n", report) + "\n");
        report.forEach(System.out::println);

        Result ba50 = results.get(4);
        assertThat(ba50.p99).isLessThan(60);
    }

    private String gapCheck() {
        Random random = new Random(SEED);
        int n = 200_000;
        int le10m = 0;
        int le30m = 0;
        int le1h = 0;
        int le1d = 0;
        for (int i = 0; i < n; i++) {
            double g = nextGap(random);
            le10m += g <= 600 ? 1 : 0;
            le30m += g <= 1800 ? 1 : 0;
            le1h += g <= 3600 ? 1 : 0;
            le1d += g <= 86400 ? 1 : 0;
        }
        return "모델 간격 이하 비율: 10분 %.1f%%, 30분 %.1f%%, 1시간 %.1f%%, 1일 %.1f%% (측정: 4.3~5.2%%, 11.6~15.7%%, 15.8~31.4%%, 65.2~81.4%%)"
                .formatted(le10m * 100.0 / n, le30m * 100.0 / n, le1h * 100.0 / n, le1d * 100.0 / n);
    }

    private static double nextGap(Random random) {
        if (random.nextDouble() < BURST_P) {
            return -Math.log(1 - random.nextDouble()) * BURST_MEAN_S;
        }
        return Math.exp(Math.log(REST_MEDIAN_S) + REST_SIGMA * random.nextGaussian());
    }

    private Result run(String name, int members, CheckPolicy policy, boolean appBucket) {
        Random random = new Random(SEED);
        double end = SIM.toSeconds();
        List<List<Double>> solves = new ArrayList<>();
        int total = 0;
        for (int m = 0; m < members; m++) {
            List<Double> s = new ArrayList<>();
            double t = random.nextDouble() * REST_MEDIAN_S;
            while (t < end) {
                s.add(t);
                t += nextGap(random);
            }
            solves.add(s);
            total += s.size();
        }
        int[] cursor = new int[members];
        double[] lastSolved = new double[members];
        java.util.Arrays.fill(lastSolved, Double.NaN);
        PriorityQueue<double[]> due = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        for (int m = 0; m < members; m++) {
            due.add(new double[] {random.nextDouble() * 10, m});
        }
        double tokens = APP_CAP;
        double tokenTime = 0;
        double clock = 0;
        long calls = 0;
        List<Double> delays = new ArrayList<>();
        Instant epoch = Instant.parse("2026-12-22T00:00:00Z");
        while (!due.isEmpty()) {
            double[] next = due.poll();
            int m = (int) next[1];
            double t = next[0];
            if (appBucket) {
                // 앱 버킷은 한 줄로 선 대기열처럼 동작한다. 토큰이 없으면 찰 때까지 시계가 간다(확인할 때가 된 순서 유지).
                clock = Math.max(clock, t);
                tokens = Math.min(APP_CAP, tokens + (clock - tokenTime) * APP_RATE);
                tokenTime = clock;
                if (tokens < 1) {
                    clock += (1 - tokens) / APP_RATE;
                    tokens = 1;
                    tokenTime = clock;
                }
                tokens -= 1;
                t = clock;
            }
            if (t >= end) {
                break;
            }
            calls++;
            List<Double> s = solves.get(m);
            while (cursor[m] < s.size() && s.get(cursor[m]) <= t) {
                delays.add(t - s.get(cursor[m]));
                lastSolved[m] = s.get(cursor[m]);
                cursor[m]++;
            }
            Instant now = epoch.plusMillis((long) (t * 1000));
            Instant solvedAt = Double.isNaN(lastSolved[m]) ? null : epoch.plusMillis((long) (lastSolved[m] * 1000));
            due.add(new double[] {t + policy.interval(solvedAt, now).toMillis() / 1000.0, m});
        }
        Collections.sort(delays);
        double p50 = delays.get((int) Math.ceil(0.50 * delays.size()) - 1);
        double p99 = delays.get((int) Math.ceil(0.99 * delays.size()) - 1);
        double max = delays.getLast();
        double hours = end / 3600;
        return new Result(name, members, total, p50, p99, max, calls / (double) members / hours);
    }
}
