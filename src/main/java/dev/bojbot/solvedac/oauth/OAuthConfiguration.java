package dev.bojbot.solvedac.oauth;

import dev.bojbot.common.crypto.TokenCipher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class OAuthConfiguration {

    /** 키가 없으면 임시 키로 띄운다. 연동은 막히고(LinkController가 거절), 재시작하면 기존 토큰은 못 읽는다. */
    @Bean
    TokenCipher tokenCipher(SolvedAcOAuthProperties properties) {
        if (properties.tokenKey() == null || properties.tokenKey().isBlank()) {
            log.warn("TOKEN_ENCRYPTION_KEY가 없어서 solved.ac 연동을 끔. 만들기: openssl rand -base64 32");
            byte[] temp = new byte[32];
            new java.security.SecureRandom().nextBytes(temp);
            return new TokenCipher(java.util.Base64.getEncoder().encodeToString(temp));
        }
        return new TokenCipher(properties.tokenKey());
    }
}
