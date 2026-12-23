package dev.bojbot.collect;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.data.entity.OutboxMessage;
import dev.bojbot.notification.data.repository.OutboxMessageRepository;
import dev.bojbot.solve.data.entity.SolveRecord;
import dev.bojbot.solve.data.repository.SolveRecordRepository;
import dev.bojbot.solvedac.dto.ActivityEvent;
import dev.bojbot.solvedac.dto.ActivityFeed;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가져온 피드를 저장한다. 풀이 기록과 보낼 알림을 한 트랜잭션에 쓴다.
 * 둘 다 적히거나 둘 다 안 적힌다. 슬랙 전송은 여기서 하지 않는다.
 */
@Component
@RequiredArgsConstructor
public class SolveRecorder {

    /**
     * 커서보다 조금 이른 이벤트까지 다시 본다. 같은 시각 이벤트, solved.ac 반영이 늦어 커서보다 이른 시각으로
     * 뒤늦게 나타난 이벤트를 놓치지 않으려고. 이미 저장한 것은 이벤트 id 유니크로 걸러진다.
     */
    static final Duration LOOKBACK = Duration.ofMinutes(10);

    private final MemberRepository memberRepository;
    private final SolveRecordRepository solveRecordRepository;
    private final OutboxMessageRepository outboxMessageRepository;
    private final Clock clock;

    /** 한 번에 다 읽은 피드를 저장한다. 새로 저장한 풀이 수를 돌려준다. */
    @Transactional
    public int record(Long memberId, ActivityFeed feed) {
        return recordPages(memberId, feed.events(), true, null);
    }

    /**
     * 이번 바퀴에 읽은 여러 페이지를 저장한다.
     * complete가 false면 lastSeenAt까지 다 못 읽은 것이다. resumeCursor를 남겨 다음 바퀴에 이어 읽고, lastSeenAt은 옮기지 않는다.
     */
    @Transactional
    public int recordPages(Long memberId, java.util.List<ActivityEvent> events, boolean complete, String resumeCursor) {
        Member member = memberRepository.findById(memberId).orElseThrow();
        ActivityFeed feed = new ActivityFeed(events, null);
        Instant newest = feed.newestOccurredAt().orElse(null);

        if (member.neverCollected()) {
            // 처음 연동한 사람은 과거 풀이로 알림 폭탄이 가지 않게, 지금 피드의 풀이를 "이미 본 것"으로만 적는다.
            // 기록해 두지 않으면 되돌아보기(LOOKBACK) 구간에 걸린 과거 풀이가 다음 수집 때 알림으로 나간다.
            for (ActivityEvent event : feed.solvedEventsOldestFirst()) {
                if (!solveRecordRepository.existsByEventId(event.id())) {
                    solveRecordRepository.save(toRecord(member, event));
                }
                member.solvedAt(event.occurredAtInstant());
            }
            member.advanceCursor(newest != null ? newest : clock.instant());
            return 0;
        }

        Instant from = member.getLastSeenAt().minus(LOOKBACK);
        int saved = 0;
        for (ActivityEvent event : feed.solvedEventsOldestFirst()) {
            // 새 건지는 시각으로, 이미 보낸 건지는 이벤트 id로 판단한다.
            if (event.occurredAtInstant().isBefore(from) || solveRecordRepository.existsByEventId(event.id())) {
                continue;
            }
            solveRecordRepository.save(toRecord(member, event));
            member.solvedAt(event.occurredAtInstant());
            outboxMessageRepository.save(OutboxMessage.pending("solve:" + event.id(),
                    SolveMessageFormatter.format(member.getHandle(), event.problem()), clock.instant(),
                    event.occurredAtInstant()));
            saved++;
        }
        if (complete) {
            member.finishBackfill(newest);
        } else {
            member.continueBackfill(resumeCursor, newest);
        }
        return saved;
    }

    private static SolveRecord toRecord(Member member, ActivityEvent event) {
        return new SolveRecord(member.getId(), event.id(), event.problem().problemId(), event.problem().level(),
                event.problem().displayTitle(), event.occurredAtInstant());
    }
}
