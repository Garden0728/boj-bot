package dev.bojbot.solvedac.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.bojbot.collect.CollectService;
import dev.bojbot.common.crypto.TokenCipher;
import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solve.data.repository.SolveRecordRepository;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredential;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredentialRepository;
import dev.bojbot.support.FeedStubs;
import dev.bojbot.support.IntegrationTest;
import dev.bojbot.support.MutableClock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.util.UriComponentsBuilder;

class LinkAndTokenTest extends IntegrationTest {

    @Autowired LinkService linkService;
    @Autowired UserTokenService userTokenService;
    @Autowired CollectService collectService;
    @Autowired MemberRepository memberRepository;
    @Autowired SolvedAcCredentialRepository credentialRepository;
    @Autowired SolveRecordRepository solveRecordRepository;
    @Autowired OutboxMessageRepository outboxMessageRepository;
    @Autowired TokenCipher cipher;
    @Autowired MutableClock clock;

    @BeforeEach
    void clean() {
        outboxMessageRepository.deleteAll();
        solveRecordRepository.deleteAll();
        credentialRepository.deleteAll();
        memberRepository.deleteAll();
        solvedAc.resetAll();
    }

    private String stateFrom(String authorizeUrl) {
        return UriComponentsBuilder.fromUriString(authorizeUrl).build().getQueryParams().getFirst("state");
    }

    private void stubTokenAndMe(String access, String refresh, String handle) {
        solvedAc.stubFor(post(urlPathEqualTo("/api/v4/oauth/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(okJson("""
                        {"access_token": "%s", "token_type": "Bearer", "expires_in": 3600,
                         "refresh_token": "%s", "scope": "profile offline.access"}
                        """.formatted(access, refresh))));
        solvedAc.stubFor(get(urlPathEqualTo("/api/v4/me")).withHeader("Authorization", equalTo("Bearer " + access))
                .willReturn(okJson("{\"id\": 1, \"handle\": \"%s\"}".formatted(handle))));
    }

    @Test
    void 연동하면_solved_ac가_알려준_아이디로_멤버와_암호화된_토큰이_저장된다() {
        stubTokenAndMe("access-1", "refresh-1", "chulsoo");
        String url = linkService.authorizeUrl(linkService.createLink("U1"));
        assertThat(url).contains("code_challenge_method=S256").contains("scope=profile%20offline.access");

        String handle = linkService.complete("code-1", stateFrom(url));

        assertThat(handle).isEqualTo("chulsoo");
        Member member = memberRepository.findByHandle("chulsoo").orElseThrow();
        assertThat(member.getSlackUserId()).isEqualTo("U1");
        SolvedAcCredential c = credentialRepository.findByMemberId(member.getId()).orElseThrow();
        assertThat(c.getAccessTokenEnc()).doesNotContain("access-1");
        assertThat(cipher.decrypt(c.getAccessTokenEnc())).isEqualTo("access-1");
        solvedAc.verify(postRequestedFor(urlPathEqualTo("/api/v4/oauth/token"))
                .withHeader("x-client-id", equalTo("test-client"))
                .withRequestBody(containing("code_verifier=")));
    }

    @Test
    void state는_한_번만_쓸_수_있다() {
        stubTokenAndMe("access-1", "refresh-1", "chulsoo");
        String state = stateFrom(linkService.authorizeUrl(linkService.createLink("U1")));
        linkService.complete("code-1", state);

        assertThatThrownBy(() -> linkService.complete("code-1", state)).isInstanceOf(LinkService.LinkException.class);
    }

    @Test
    void 다른_슬랙_사용자에_이미_연동된_solved_ac_계정은_거절한다() {
        memberRepository.save(new Member("U-other", "chulsoo", clock.instant()));
        stubTokenAndMe("access-1", "refresh-1", "chulsoo");
        String state = stateFrom(linkService.authorizeUrl(linkService.createLink("U1")));

        assertThatThrownBy(() -> linkService.complete("code-1", state)).isInstanceOf(LinkService.LinkException.class);
    }

    @Test
    void 만료가_가까운_토큰을_여러_스레드가_동시에_요청해도_갱신은_한_번만_한다() throws Exception {
        Member member = memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        credentialRepository.save(SolvedAcCredential.issue(member.getId(), cipher.encrypt("old-access"),
                cipher.encrypt("refresh-1"), clock.instant().plusSeconds(60), "profile offline.access", clock.instant()));
        // 진짜 solved.ac처럼: refresh-1은 한 번만 쓸 수 있고, 두 번째로 내면 invalid_grant(그 로그인 전체가 끊김)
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

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Optional<String>> task = () -> {
            start.await();
            return userTokenService.accessTokenFor(member.getId());
        };
        List<Future<Optional<String>>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(task));
        }
        start.countDown();
        for (Future<Optional<String>> f : futures) {
            assertThat(f.get()).contains("new-access");
        }
        pool.shutdown();

        solvedAc.verify(1, postRequestedFor(urlPathEqualTo("/api/v4/oauth/token")));
        SolvedAcCredential c = credentialRepository.findByMemberId(member.getId()).orElseThrow();
        assertThat(c.active()).isTrue();
        assertThat(c.getRefreshCount()).isEqualTo(1);
        assertThat(cipher.decrypt(c.getRefreshTokenEnc())).isEqualTo("refresh-2");
    }

    @Test
    void 갱신이_invalid_grant로_거절되면_연동을_끊고_빈_값을_준다() {
        Member member = memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        credentialRepository.save(SolvedAcCredential.issue(member.getId(), cipher.encrypt("old-access"),
                cipher.encrypt("refresh-x"), clock.instant().plusSeconds(10), "profile offline.access", clock.instant()));
        solvedAc.stubFor(post(urlPathEqualTo("/api/v4/oauth/token")).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json").withBody("{\"error\": \"invalid_grant\"}")));

        assertThat(userTokenService.accessTokenFor(member.getId())).isEmpty();
        assertThat(credentialRepository.findByMemberId(member.getId()).orElseThrow().active()).isFalse();
    }

    @Test
    void 연동한_사람은_사용자_토큰으로_부르고_토큰이_무효면_앱_버킷으로_다시_부른다() {
        Member member = memberRepository.save(new Member("U1", "chulsoo", clock.instant()));
        credentialRepository.save(SolvedAcCredential.issue(member.getId(), cipher.encrypt("user-access"),
                cipher.encrypt("refresh-1"), clock.instant().plus(Duration.ofHours(1)), "profile", clock.instant()));
        solvedAc.stubFor(get(urlPathEqualTo("/api/v4/users/chulsoo/activity/feed")).atPriority(1)
                .withHeader("Authorization", equalTo("Bearer user-access"))
                .willReturn(aResponse().withStatus(401)));
        FeedStubs.stubFeed(solvedAc, "chulsoo", FeedStubs.solve(10, 1000, 1, "A+B"));

        collectService.collect(memberRepository.findById(member.getId()).orElseThrow());

        solvedAc.verify(getRequestedFor(urlPathEqualTo("/api/v4/users/chulsoo/activity/feed"))
                .withHeader("Authorization", equalTo("Bearer user-access")));
        assertThat(credentialRepository.findByMemberId(member.getId()).orElseThrow().active()).isFalse();
        assertThat(memberRepository.findById(member.getId()).orElseThrow().getLastSeenAt()).isNotNull();
    }
}
