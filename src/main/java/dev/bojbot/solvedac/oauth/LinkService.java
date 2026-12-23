package dev.bojbot.solvedac.oauth;

import dev.bojbot.common.crypto.TokenCipher;
import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredential;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredentialRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 슬랙 사용자 ↔ solved.ac 계정 연동 (OAuth 2.0 authorization code + PKCE S256).
 *
 * 1. createLink(slackUserId): 일회용 연동 링크 토큰을 만든다(슬랙 /연동이 부를 자리)
 * 2. authorizeUrl(linkToken): state와 code_verifier를 만들어 Redis에 10분 두고 solved.ac 로그인 주소를 돌려준다
 * 3. complete(code, state): state를 꺼내며 지우고(GETDEL, 한 번만 쓰임) 코드를 토큰으로 바꾸고, /me로 handle을 확인해 멤버와 토큰을 저장한다
 * handle은 사용자가 입력하지 않고 solved.ac가 알려준 값을 쓴다. 남의 아이디를 등록할 수 없다.
 */
@Service
@RequiredArgsConstructor
public class LinkService {

    private static final String LINK_PREFIX = "oauth:link:";
    private static final String STATE_PREFIX = "oauth:state:";

    private final StringRedisTemplate redis;
    private final SolvedAcOAuthProperties properties;
    private final dev.bojbot.solvedac.SolvedAcProperties solvedAcProperties;
    private final SolvedAcOAuthClient oauthClient;
    private final MemberRepository memberRepository;
    private final SolvedAcCredentialRepository credentialRepository;
    private final TokenCipher cipher;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public String createLink(String slackUserId) {
        String linkToken = randomToken(24);
        redis.opsForValue().set(LINK_PREFIX + linkToken, slackUserId, properties.stateTtl());
        return linkToken;
    }

    public String authorizeUrl(String linkToken) {
        String slackUserId = redis.opsForValue().getAndDelete(LINK_PREFIX + linkToken);
        if (slackUserId == null) {
            throw new LinkException("연동 링크가 없거나 만료됨. 슬랙에서 다시 요청해 주세요");
        }
        String state = randomToken(24);
        String verifier = randomToken(48);
        redis.opsForValue().set(STATE_PREFIX + state, slackUserId + " " + verifier, properties.stateTtl());
        return UriComponentsBuilder.fromUriString(properties.authorizeUrl())
                .queryParam("response_type", "code")
                .queryParam("client_id", solvedAcProperties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("scope", properties.scope())
                .queryParam("state", state)
                .queryParam("code_challenge", challenge(verifier))
                .queryParam("code_challenge_method", "S256")
                .encode()
                .build()
                .toUriString();
    }

    /** 연동된 solved.ac handle을 돌려준다. */
    @Transactional
    public String complete(String code, String state) {
        String saved = state == null ? null : redis.opsForValue().getAndDelete(STATE_PREFIX + state);
        if (saved == null) {
            throw new LinkException("state가 없거나 이미 쓰였거나 만료됨");
        }
        String slackUserId = saved.substring(0, saved.indexOf(' '));
        String verifier = saved.substring(saved.indexOf(' ') + 1);

        TokenResponse token = oauthClient.exchangeCode(code, properties.redirectUri(), verifier);
        String handle = oauthClient.handleOf(token.accessToken());
        Instant now = clock.instant();

        Member member = memberRepository.findByHandle(handle).orElse(null);
        if (member != null && !member.getSlackUserId().equals(slackUserId)) {
            throw new LinkException("이 solved.ac 계정은 이미 다른 슬랙 사용자에 연동됨");
        }
        if (member == null) {
            member = memberRepository.findBySlackUserId(slackUserId).orElse(null);
            if (member != null && !member.getHandle().equals(handle)) {
                throw new LinkException("이 슬랙 사용자는 이미 다른 solved.ac 계정(" + member.getHandle() + ")에 연동됨");
            }
        }
        if (member == null) {
            member = memberRepository.save(new Member(slackUserId, handle, now));
        }
        String access = cipher.encrypt(token.accessToken());
        String refresh = token.refreshToken() == null ? null : cipher.encrypt(token.refreshToken());
        Instant expiresAt = now.plusSeconds(token.expiresIn());
        Long memberId = member.getId();
        credentialRepository.findByMemberId(memberId).ifPresentOrElse(
                c -> c.replace(access, refresh, expiresAt, token.scope(), now),
                () -> credentialRepository.save(SolvedAcCredential.issue(memberId, access, refresh, expiresAt,
                        token.scope(), now)));
        return handle;
    }

    private String randomToken(int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static class LinkException extends RuntimeException {
        public LinkException(String message) {
            super(message);
        }
    }
}
