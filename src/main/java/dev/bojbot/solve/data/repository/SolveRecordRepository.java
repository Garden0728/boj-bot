package dev.bojbot.solve.data.repository;

import dev.bojbot.solve.data.entity.SolveRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SolveRecordRepository extends JpaRepository<SolveRecord, Long> {

    boolean existsByEventId(Long eventId);
}
