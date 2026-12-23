package dev.bojbot.notification;

import dev.bojbot.notification.slack.SlackNotifier;
import dev.bojbot.notification.slack.SlackProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** 데모가 아니면: 슬랙 토큰과 채널이 있으면 진짜 슬랙, 없으면 로그로만 찍는다. */
@Slf4j
@Configuration
public class NotifierConfiguration {

    @Bean
    @Profile("!demo")
    Notifier notifier(SlackProperties slack) {
        if (slack.configured()) {
            log.info("알림: 진짜 슬랙으로 보냄 (채널 {}...)", slack.channelId().substring(0, 1));
            return new SlackNotifier(slack);
        }
        log.warn("알림: SLACK_BOT_TOKEN 또는 SLACK_CHANNEL_ID가 없어서 로그로만 찍음");
        return new LoggingNotifier();
    }
}
