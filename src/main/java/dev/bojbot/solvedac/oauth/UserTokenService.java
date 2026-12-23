package dev.bojbot.solvedac.oauth;

import dev.bojbot.common.crypto.TokenCipher;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredential;
import dev.bojbot.solvedac.oauth.data.SolvedAcCredentialRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 멤버의 solved.ac access token을 내준다. 만료가 가까우면 갱신한다.
 *
 * refresh token은 한 번 쓰면 바뀌고, 이미 쓴 걸 다시 내면 solved.ac가 그 로그인을 통째로 끊는다(스펙).
 * 그래서 갱신은 행 잠금(FOR UPDATE) 안에서 하고, 잠금을 얻은 뒤 만료를 다시 본다(먼저 갱신한 쪽이 있으면 그 토큰을 쓴다).
 * 외부 호출을 잠금 안에서 하는 대가로, 같은 멤버의 갱신은 한 번에 하나만 돈다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserTokenService {

    private final SolvedAcCredentialRepository repository;
    private final SolvedAcOAuthClient oauthClient;
    private final TokenCipher cipher;
    private final SolvedAcOAuthProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public boolean hasActiveToken(Long memberId) {
        return repository.findByMemberId(memberId).map(SolvedAcCredential::active).orElse(false);
    }

    /** 쓸 수 있는 토큰. 연동 안 했거나 끊겼으면 빈 값(앱 공유 버킷으로 부른다). */
    public Optional<String> accessTokenFor(Long memberId) {
        Optional<SolvedAcCredential> found = repository.findByMemberId(memberId);
        if (found.isEmpty() || !found.get().active()) {
            return Optional.empty();
        }
        if (!needsRefresh(found.get())) {
            return Optional.of(cipher.decrypt(found.get().getAccessTokenEnc()));
        }
        return refresh(memberId);
    }

    Optional<String> refresh(Long memberId) {
        return transactionTemplate.execute(status -> {
            SolvedAcCredential credential = repository.lockByMemberId(memberId).orElse(null);
            if (credential == null || !credential.active()) {
                return Optional.<String>empty();
            }
            if (!needsRefresh(credential)) {
                // 잠금을 기다리는 동안 다른 쪽이 이미 갱신했다.
                return Optional.of(cipher.decrypt(credential.getAccessTokenEnc()));
            }
            if (credential.getRefreshTokenEnc() == null) {
                credential.revoke("refresh token 없음(offline.access 없이 연동됨)", clock.instant());
                return Optional.<String>empty();
            }
            try {
                TokenResponse token = oauthClient.refresh(cipher.decrypt(credential.getRefreshTokenEnc()));
                Instant now = clock.instant();
                credential.refreshed(cipher.encrypt(token.accessToken()),
                        token.refreshToken() == null ? null : cipher.encrypt(token.refreshToken()),
                        now.plusSeconds(token.expiresIn()), token.scope(), now);
                log.info("solved.ac 토큰 갱신 member={} 다음 만료={}", memberId, credential.getExpiresAt());
                return Optional.of(token.accessToken());
            } catch (SolvedAcOAuthException e) {
                if (e.invalidGrant() || e.getStatus() == 401) {
                    credential.revoke("갱신 거절: " + e.getError(), clock.instant());
                    log.warn("solved.ac 토큰 갱신 거절, 연동 끊김 처리 member={} error={}", memberId, e.getError());
                    return Optional.<String>empty();
                }
                throw e;
            }
        });
    }

    /** 피드 호출이 사용자 토큰 때문에 401이 났다. 연동을 끊고 앱 공유 버킷으로 돌린다. */
    public void markRevoked(Long memberId, String reason) {
        transactionTemplate.executeWithoutResult(status -> repository.lockByMemberId(memberId)
                .ifPresent(c -> c.revoke(reason, clock.instant())));
    }

    private boolean needsRefresh(SolvedAcCredential credential) {
        return !credential.getExpiresAt().isAfter(clock.instant().plus(properties.refreshBefore()));
    }
}
