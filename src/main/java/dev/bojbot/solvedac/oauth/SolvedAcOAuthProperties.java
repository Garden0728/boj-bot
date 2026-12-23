package dev.bojbot.solvedac.oauth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * authorizeUrl: 사용자를 보낼 solved.ac 로그인 주소. redirectUri: 개발자 콘솔에 등록한 것과 정확히 같아야 한다.
 * scope: profile은 항상 들어간다. offline.access가 있어야 refresh token이 온다(1시간짜리 access token 갱신용).
 * refreshBefore: 만료까지 이만큼 남으면 미리 갱신한다.
 */
@ConfigurationProperties("solvedac.oauth")
public record SolvedAcOAuthProperties(String authorizeUrl, String redirectUri, String scope, String tokenKey,
                                      Duration refreshBefore, Duration stateTtl) {

    public SolvedAcOAuthProperties {
        if (authorizeUrl == null || authorizeUrl.isBlank()) {
            authorizeUrl = "https://solved.ac/oauth/authorize";
        }
        if (scope == null || scope.isBlank()) {
            scope = "profile offline.access";
        }
        if (refreshBefore == null) {
            refreshBefore = Duration.ofMinutes(5);
        }
        if (stateTtl == null) {
            stateTtl = Duration.ofMinutes(10);
        }
    }

    public boolean configured() {
        return redirectUri != null && !redirectUri.isBlank() && tokenKey != null && !tokenKey.isBlank();
    }
}
