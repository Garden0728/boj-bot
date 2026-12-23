package dev.bojbot.collect;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * feedLimit: 한 페이지에 받을 이벤트 수(solved.ac 최대 500). 호출 1번 비용은 같아서 크게 받는다.
 * maxPages: 한 사람당 한 바퀴에 넘길 최대 페이지 수. 한 사람이 호출 한도를 다 먹지 않게 한다.
 * mode: priority(기본, 사람마다 다음 확인 시각) 또는 fixed(1분마다 전원, 비교용 기준선).
 * hotInterval, coldInterval, hotWindow: 시간 지역성. hotWindow 안에 푼 사람은 hotInterval, 아니면 coldInterval마다 확인.
 *   coldInterval은 SLO(p99 60초)보다 짧아야 한다. 조용하던 사람의 첫 풀이도 그 안에 잡아야 하니까.
 * retryDelay: 일시 장애로 실패했을 때 그 사람을 다시 볼 때까지.
 */
@ConfigurationProperties("collector")
public record CollectorProperties(int feedLimit, int maxPages, String mode, Duration hotInterval,
                                  Duration coldInterval, Duration hotWindow, Duration retryDelay) {

    public CollectorProperties {
        if (feedLimit <= 0) {
            feedLimit = 500;
        }
        if (maxPages <= 0) {
            maxPages = 5;
        }
        if (mode == null || mode.isBlank()) {
            mode = "priority";
        }
        if (hotInterval == null) {
            hotInterval = Duration.ofSeconds(10);
        }
        if (coldInterval == null) {
            coldInterval = Duration.ofSeconds(40);
        }
        if (hotWindow == null) {
            hotWindow = Duration.ofMinutes(30);
        }
        if (retryDelay == null) {
            retryDelay = Duration.ofSeconds(10);
        }
    }

    /** 테스트와 실험용. 나머지는 기본값. */
    public static CollectorProperties paging(int feedLimit, int maxPages) {
        return new CollectorProperties(feedLimit, maxPages, null, null, null, null, null);
    }
}
