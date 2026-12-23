package dev.bojbot.solvedac.oauth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import dev.bojbot.solvedac.SolvedAcProperties;
import java.net.http.HttpClient;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * solved.ac OAuth 토큰 엔드포인트와 /api/v4/me.
 * 스펙(2026-12-22 확인): access token 1시간, refresh token은 offline.access일 때만 오고 90일, 한 번 쓰면 새 것으로 바뀐다.
 * 이미 쓴 refresh token을 다시 내면 복사된 걸로 보고 그 로그인의 모든 토큰을 끊는다.
 */
@Component
public class SolvedAcOAuthClient {

    private final RestClient restClient;

    public SolvedAcOAuthClient(SolvedAcProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.readTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(factory)
                .defaultHeader("x-client-id", properties.clientId())
                .defaultHeader("x-client-secret", properties.clientSecret())
                .build();
    }

    public TokenResponse exchangeCode(String code, String redirectUri, String codeVerifier) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("code_verifier", codeVerifier);
        return token(form);
    }

    public TokenResponse refresh(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        return token(form);
    }

    /** 토큰이 누구 것인지. */
    public String handleOf(String accessToken) {
        Me me = restClient.get().uri("/api/v4/me")
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(Me.class);
        if (me == null || me.handle() == null) {
            throw new SolvedAcOAuthException(200, "invalid_response", "/api/v4/me 응답에 handle이 없음");
        }
        return me.handle();
    }

    private TokenResponse token(MultiValueMap<String, String> form) {
        return restClient.post().uri("/api/v4/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange((request, response) -> {
                    int status = response.getStatusCode().value();
                    if (status != 200) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> error = response.bodyTo(Map.class);
                        String code = error == null ? null : String.valueOf(error.get("error"));
                        throw new SolvedAcOAuthException(status, code, "solved.ac 토큰 요청 실패 " + status + " " + code);
                    }
                    return response.bodyTo(TokenResponse.class);
                });
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Me(Long id, String handle) {
    }
}
