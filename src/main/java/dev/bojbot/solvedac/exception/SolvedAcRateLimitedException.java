package dev.bojbot.solvedac.exception;

import java.time.Duration;
import lombok.Getter;

/** 429. retryAfter만큼 기다리면 된다. */
@Getter
public class SolvedAcRateLimitedException extends SolvedAcException {

    private final Duration retryAfter;

    public SolvedAcRateLimitedException(Duration retryAfter) {
        super("solved.ac 호출 한도 초과, " + retryAfter.toSeconds() + "초 뒤 다시");
        this.retryAfter = retryAfter;
    }

    @Override
    public boolean retryable() {
        return true;
    }
}
