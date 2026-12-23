package dev.bojbot.solvedac.exception;

import lombok.Getter;

/** 404, 429를 뺀 4xx. 클라이언트 자격 증명이 틀렸거나 요청이 잘못됐다. 설정을 고쳐야 한다. */
@Getter
public class SolvedAcRejectedException extends SolvedAcException {

    private final int status;

    public SolvedAcRejectedException(int status) {
        super("solved.ac가 요청을 거절함: " + status);
        this.status = status;
    }

    @Override
    public boolean retryable() {
        return false;
    }
}
