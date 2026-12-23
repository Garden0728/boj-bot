package dev.bojbot.notification.slack;

/** 슬랙 API가 실패를 돌려줬다. HTTP 200이어도 ok=false면 실패다. */
public class SlackApiException extends RuntimeException {

    public SlackApiException(String message) {
        super(message);
    }

    public SlackApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
