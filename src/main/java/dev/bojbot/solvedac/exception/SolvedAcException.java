package dev.bojbot.solvedac.exception;

/** solved.ac 호출 실패. retryable()로 다시 해볼 만한지 알려준다. */
public abstract class SolvedAcException extends RuntimeException {

    protected SolvedAcException(String message) {
        super(message);
    }

    protected SolvedAcException(String message, Throwable cause) {
        super(message, cause);
    }

    public abstract boolean retryable();
}
