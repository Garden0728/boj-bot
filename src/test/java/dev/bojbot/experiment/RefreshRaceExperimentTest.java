package dev.bojbot.experiment;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;

import dev.bojbot.common.crypto.TokenCipher;
import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.solvedac.oauth.SolvedAcOAuthClient;
import dev.bojbot.solvedac.oauth.SolvedAcOAuthException;
import dev.bojbot.solvedac.oauth.UserTokenService;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredential;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredentialRepository;
import dev.bojbot.support.IntegrationTest;
import dev.bojbot.support.MutableClock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 토큰 갱신 경쟁 실험. 만료가 가까운 토큰을 8개 스레드가 동시에 쓰려 할 때.
 * solved.ac 스펙: refresh token은 한 번만 쓸 수 있고, 다시 내면 그 로그인 전체를 끊는다.
 * 잠금 없이 갱신 vs 행 잠금(UserTokenService)을 비교한다. 결과는 build/experiments/refresh-race.txt
 */
class RefreshRaceExperimentTest extends IntegrationTest {

    static final int THREADS = 8;

    @Autowired MemberRepository memberRepository;
    @Autowired SolvedAcCredentialRepository credentialRepository;
    @Autowired UserTokenService userTokenService;
    @Autowired SolvedAcOAuthClient oauthClient;
    @Autowired TokenCipher cipher;
    @Autowired MutableClock clock;

    @BeforeEach
    void clean() {
        credentialRepository.deleteAll();
        memberRepository.deleteAll();
        solvedAc.resetAll();
    }

    private Long setUp() {
        Member member = memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        credentialRepository.save(SolvedAcCredential.issue(member.getId(), cipher.encrypt("old-access"),
                cipher.encrypt("refresh-1"), clock.instant().plusSeconds(60), "profile offline.access", clock.instant()));
        solvedAc.stubFor(post(urlPathEqualTo("/api/v4/oauth/token")).inScenario("rotation").whenScenarioStateIs(STARTED)
                .withRequestBody(containing("refresh_token=refresh-1"))
                .willReturn(okJson("""
                        {"access_token": "new-access", "token_type": "Bearer", "expires_in": 3600,
                         "refresh_token": "refresh-2", "scope": "profile offline.access"}
                        """).withFixedDelay(300))
                .willSetStateTo("used"));
        solvedAc.stubFor(post(urlPathEqualTo("/api/v4/oauth/token")).inScenario("rotation").whenScenarioStateIs("used")
                .withRequestBody(containing("refresh_token=refresh-1"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"error\": \"invalid_grant\"}")));
        return member.getId();
    }

    @Test
    void 갱신_경쟁() throws Exception {
        Long a = setUp();
        Outcome naive = race(() -> naiveRefresh(a));
        int naiveCalls = solvedAc.countRequestsMatching(postRequestedFor(urlPathEqualTo("/api/v4/oauth/token")).build()).getCount();
        clean();
        Long b = setUp();
        Outcome locked = race(() -> userTokenService.accessTokenFor(b).orElse(null));
        int lockedCalls = solvedAc.countRequestsMatching(postRequestedFor(urlPathEqualTo("/api/v4/oauth/token")).build()).getCount();
        boolean lockedActive = credentialRepository.findByMemberId(b).orElseThrow().active();

        // 가짜 solved.ac는 동시에 들어온 요청을 모두 첫 사용으로 받아 줬다(재사용 거절을 흉내 내지 못함).
        // 그래서 결과는 "같은 refresh token을 몇 번 냈나"로 본다. 진짜 solved.ac는 두 번째부터 그 로그인 전체를 끊는다(스펙).
        List<String> report = List.of(
                "스레드 %d개가 만료 직전 토큰을 동시에 요청. 스펙: refresh token 1회용, 다시 내면 그 로그인의 모든 토큰이 끊김".formatted(THREADS),
                "%-24s %10s %16s %12s".formatted("방식", "갱신 호출", "같은 토큰 재사용", "새 토큰 받음"),
                "%-24s %10d %16d %12d".formatted("잠금 없음", naiveCalls, naiveCalls - 1, naive.ok),
                "%-24s %10d %16d %12d   연동 유지=%s".formatted("행 잠금 + 다시 확인", lockedCalls, lockedCalls - 1, locked.ok, lockedActive));
        Path out = Path.of("build/experiments/refresh-race.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, String.join("\n", report) + "\n");
        report.forEach(System.out::println);

        assertThat(lockedCalls).isEqualTo(1);
        assertThat(locked.ok).isEqualTo(THREADS);
    }

    /** 잠금 없이: 각자 읽고, 각자 갱신하고, 각자 저장한다. */
    private String naiveRefresh(Long memberId) {
        SolvedAcCredential c = credentialRepository.findByMemberId(memberId).orElseThrow();
        try {
            var token = oauthClient.refresh(cipher.decrypt(c.getRefreshTokenEnc()));
            return token.accessToken();
        } catch (SolvedAcOAuthException e) {
            return null;
        }
    }

    record Outcome(int ok, int failed) {
    }

    private Outcome race(java.util.concurrent.Callable<String> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        for (Future<String> f : futures) {
            String v;
            try {
                v = f.get();
            } catch (Exception e) {
                v = null;
            }
            if ("new-access".equals(v)) {
                ok.incrementAndGet();
            } else {
                failed.incrementAndGet();
            }
        }
        pool.shutdown();
        return new Outcome(ok.get(), failed.get());
    }
}
