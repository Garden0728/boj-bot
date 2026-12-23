package dev.bojbot.solvedac.oauth;

import lombok.Getter;

/** 토큰 교환, 갱신 실패. error는 RFC 6749 코드(invalid_grant 등). invalid_grant면 그 로그인은 끝난 것. */
@Getter
public class SolvedAcOAuthException extends RuntimeException {

    private final int status;
    private final String error;

    public SolvedAcOAuthException(int status, String error, String message) {
        super(message);
        this.status = status;
        this.error = error;
    }

    public boolean invalidGrant() {
        return "invalid_grant".equals(error);
    }
}
