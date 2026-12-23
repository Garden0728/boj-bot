package dev.bojbot.collect;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.solvedac.exception.SolvedAcException;
import dev.bojbot.solvedac.exception.SolvedAcRateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 1초마다 "확인할 때가 된" 멤버만 확인한다. 다음 확인 시각은 시간 지역성(CheckPolicy)으로 정한다.
 * 사용자 토큰으로 연동한 사람은 사용자 버킷을 쓰고, 아닌 사람만 앱 공유 버킷(AppBucketLimiter)을 아낀다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "collector.mode", havingValue = "priority", matchIfMissing = true)
public class PriorityCollector {

    static final int MAX_PER_TICK = 100;
    static final Duration NOT_FOUND_DELAY = Duration.ofHours(1);

    private final MemberRepository memberRepository;
    private final CollectService collectService;
    private final AppBucketLimiter appBucket;
    private final CollectorStats collectorStats;
    private final CheckPolicy policy;
    private final CollectorProperties properties;
    private final Clock clock;

    public PriorityCollector(MemberRepository memberRepository, CollectService collectService, AppBucketLimiter appBucket,
                             CollectorStats collectorStats, CollectorProperties properties, Clock clock) {
        this.memberRepository = memberRepository;
        this.collectService = collectService;
        this.appBucket = appBucket;
        this.collectorStats = collectorStats;
        this.policy = CheckPolicy.from(properties);
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${collector.tick:PT1S}")
    public void scheduled() {
        tick();
    }

    public FixedIntervalCollector.RoundResult tick() {
        Instant now = clock.instant();
        List<Member> due = memberRepository.findDue(now, Limit.of(MAX_PER_TICK));
        int checked = 0;
        int failed = 0;
        int saved = 0;
        boolean limited = false;
        for (Member member : due) {
            boolean userToken = collectService.usesUserToken(member);
            if (!userToken && !appBucket.tryAcquire()) {
                limited = true;
                continue; // 앱 버킷이 모자라다. 다음 틱에 다시 본다(nextCheckAt 그대로라 우선순위 유지)
            }
            Instant next;
            try {
                saved += collectService.collect(member);
                checked++;
                Member fresh = memberRepository.findById(member.getId()).orElse(member);
                next = clock.instant().plus(policy.interval(fresh.getLastSolvedAt(), clock.instant()));
            } catch (SolvedAcRateLimitedException e) {
                failed++;
                limited = true;
                if (!userToken) {
                    appBucket.pause(e.getRetryAfter());
                }
                next = clock.instant().plus(e.getRetryAfter());
            } catch (SolvedAcException e) {
                failed++;
                next = clock.instant().plus(e.retryable() ? properties.retryDelay() : NOT_FOUND_DELAY);
                log.warn("{} 수집 실패 (다시 시도 가능={}): {}", member.getHandle(), e.retryable(), e.getMessage());
            }
            memberRepository.updateNextCheckAt(member.getId(), next);
        }
        FixedIntervalCollector.RoundResult result =
                new FixedIntervalCollector.RoundResult(due.size(), checked, failed, saved, limited);
        if (!due.isEmpty()) {
            collectorStats.recordRound(result);
        }
        return result;
    }
}
