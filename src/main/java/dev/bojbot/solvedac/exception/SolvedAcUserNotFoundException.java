package dev.bojbot.solvedac.exception;

import lombok.Getter;

/** 404. 아이디가 없거나 바뀌었다. 다시 해도 소용없다. */
@Getter
public class SolvedAcUserNotFoundException extends SolvedAcException {

    private final String handle;

    public SolvedAcUserNotFoundException(String handle) {
        super("solved.ac에 없는 아이디: " + handle);
        this.handle = handle;
    }

    @Override
    public boolean retryable() {
        return false;
    }
}
