package dev.bojbot.collect;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.solvedac.SolvedAcClient;
import dev.bojbot.solvedac.dto.ActivityEvent;
import dev.bojbot.solvedac.dto.ActivityFeed;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 한 사람의 피드를 가져와 저장한다. solved.ac 호출은 트랜잭션 밖에서 한다.
 *
 * 마지막으로 본 시각(lastSeenAt)에 닿을 때까지 페이지를 넘긴다. 한 페이지만 읽고 커서를 옮기면,
 * 장애 뒤 밀린 이벤트가 한 페이지를 넘을 때 넘친 만큼 영영 안 읽힌다.
 * 한 바퀴에 maxPages까지만 읽고, 못 다 읽으면 어디까지 읽었는지 남겨서 다음 바퀴에 이어 읽는다.
 */
@Service
@RequiredArgsConstructor
public class CollectService {

    private final SolvedAcClient solvedAcClient;
    private final SolveRecorder solveRecorder;
    private final CollectorProperties properties;
    private final dev.bojbot.solvedac.oauth.UserTokenService userTokenService;

    /** 연동한 사람은 그 사람 토큰으로, 아니면 앱 공유 버킷으로. 토큰이 무효면 연동을 끊고 한 번 더 앱 버킷으로. */
    public int collect(Member member) {
        String token = userTokenService.accessTokenFor(member.getId()).orElse(null);
        try {
            return collect(member, token);
        } catch (dev.bojbot.solvedac.exception.SolvedAcUserTokenInvalidException e) {
            userTokenService.markRevoked(member.getId(), "피드 호출 401");
            return collect(member, null);
        }
    }

    /** 이 사람을 사용자 토큰으로 부르는지. 수집기가 앱 공유 버킷을 아낄 때 본다. */
    public boolean usesUserToken(Member member) {
        return userTokenService.hasActiveToken(member.getId());
    }

    int collect(Member member, String token) {
        if (member.neverCollected()) {
            // 처음 연동한 사람은 지금 피드 한 장으로 시작 지점만 잡는다. 과거는 읽지 않는다.
            return solveRecorder.record(member.getId(),
                    solvedAcClient.fetchActivityFeed(member.getHandle(), properties.feedLimit(), null, token));
        }

        Instant stopAt = member.getLastSeenAt().minus(SolveRecorder.LOOKBACK);
        List<ActivityEvent> events = new ArrayList<>();
        String before = member.getBackfillCursor();
        for (int page = 0; page < properties.maxPages(); page++) {
            ActivityFeed feed = solvedAcClient.fetchActivityFeed(member.getHandle(), properties.feedLimit(), before, token);
            events.addAll(feed.events());
            boolean reachedLastSeen = feed.events().isEmpty()
                    || feed.oldestOccurredAt().map(oldest -> oldest.isBefore(stopAt)).orElse(true);
            before = feed.nextCursor();
            if (reachedLastSeen || before == null) {
                return solveRecorder.recordPages(member.getId(), events, true, null);
            }
        }
        // 이번 바퀴에 다 못 읽었다. 읽은 만큼 저장하고 다음 바퀴에 before부터 이어 읽는다.
        return solveRecorder.recordPages(member.getId(), events, false, before);
    }
}
