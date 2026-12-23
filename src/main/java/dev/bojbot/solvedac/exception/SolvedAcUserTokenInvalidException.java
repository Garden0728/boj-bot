package dev.bojbot.solvedac.exception;

/** 사용자 토큰이 무효(401). 그 사람 연동을 끊고 앱 공유 버킷으로 다시 부르면 된다. */
public class SolvedAcUserTokenInvalidException extends SolvedAcException {

    public SolvedAcUserTokenInvalidException(String handle) {
        super("solved.ac 사용자 토큰 무효: " + handle);
    }

    @Override
    public boolean retryable() {
        return true;
    }
}
