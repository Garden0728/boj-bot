package dev.bojbot.notification.data.repository;

import dev.bojbot.notification.data.entity.OutboxMessage;
import dev.bojbot.notification.data.entity.OutboxStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxMessageRepository extends JpaRepository<OutboxMessage, Long> {

    List<OutboxMessage> findByStatusInOrderByIdAsc(Collection<OutboxStatus> statuses, Limit limit);

    long countByStatus(OutboxStatus status);

    java.util.Optional<OutboxMessage> findFirstByStatusInOrderByIdAsc(Collection<OutboxStatus> statuses);

    List<OutboxMessage> findBySentAtAfter(java.time.Instant since);
}
