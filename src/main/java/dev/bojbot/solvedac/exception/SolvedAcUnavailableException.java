package dev.bojbot.solvedac.exception;

/** 5xx, 연결 실패, 타임아웃. 잠시 뒤 다시 해볼 만하다. */
public class SolvedAcUnavailableException extends SolvedAcException {

    public SolvedAcUnavailableException(String message) {
        super(message);
    }

    public SolvedAcUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public boolean retryable() {
        return true;
    }
}
