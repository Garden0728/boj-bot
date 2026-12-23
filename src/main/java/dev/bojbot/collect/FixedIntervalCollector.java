package dev.bojbot.collect;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.solvedac.exception.SolvedAcException;
import dev.bojbot.solvedac.exception.SolvedAcRateLimitedException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 기준선. 1분마다 모든 사람을 차례로 확인한다.
 * 3단계에서 우선순위 수집기와 비교하려고 일부러 단순하게 둔다.
 */
@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "collector.mode", havingValue = "fixed")
@RequiredArgsConstructor
public class FixedIntervalCollector {

    private final MemberRepository memberRepository;
    private final CollectService collectService;
    private final CollectorStats collectorStats;

    @Scheduled(fixedDelayString = "${collector.fixed-delay:PT1M}")
    public void scheduled() {
        collectAll();
    }

    public RoundResult collectAll() {
        RoundResult result = runRound();
        collectorStats.recordRound(result);
        return result;
    }

    private RoundResult runRound() {
        List<Member> members = memberRepository.findAll();
        int checked = 0;
        int failed = 0;
        int saved = 0;
        for (Member member : members) {
            try {
                saved += collectService.collect(member);
                checked++;
            } catch (SolvedAcRateLimitedException e) {
                // 한도가 바닥났다. 이번 바퀴는 여기서 멈추고 나머지는 다음 바퀴에.
                log.warn("호출 한도 초과, {}명 남기고 이번 바퀴 중단", members.size() - checked - failed);
                return new RoundResult(members.size(), checked, failed, saved, true);
            } catch (SolvedAcException e) {
                failed++;
                log.warn("{} 수집 실패 (다시 시도 가능={}): {}", member.getHandle(), e.retryable(), e.getMessage());
            }
        }
        return new RoundResult(members.size(), checked, failed, saved, false);
    }

    public record RoundResult(int members, int checked, int failed, int saved, boolean rateLimited) {
    }
}
