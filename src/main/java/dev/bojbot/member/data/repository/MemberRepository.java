package dev.bojbot.member.data.repository;

import dev.bojbot.member.data.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {

    java.util.Optional<Member> findByHandle(String handle);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update Member m set m.nextCheckAt = :at where m.id = :id")
    void updateNextCheckAt(@org.springframework.data.repository.query.Param("id") Long id,
                           @org.springframework.data.repository.query.Param("at") java.time.Instant at);

    java.util.Optional<Member> findBySlackUserId(String slackUserId);

    /** 확인할 때가 된 멤버, 오래 기다린 순. nextCheckAt이 비어 있으면(새 멤버) 맨 먼저. */
    @org.springframework.data.jpa.repository.Query(
            "select m from Member m where m.nextCheckAt is null or m.nextCheckAt <= :now order by m.nextCheckAt asc nulls first")
    java.util.List<Member> findDue(@org.springframework.data.repository.query.Param("now") java.time.Instant now,
                                   org.springframework.data.domain.Limit limit);
}
