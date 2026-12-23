package dev.bojbot.solvedac.oauth.data;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SolvedAcCredentialRepository extends JpaRepository<SolvedAcCredential, Long> {

    Optional<SolvedAcCredential> findByMemberId(Long memberId);

    /** 갱신할 때 행을 잠근다(SELECT ... FOR UPDATE). 서버 두 대, 스레드 두 개가 같은 refresh token을 두 번 쓰지 않게. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from SolvedAcCredential c where c.memberId = :memberId")
    Optional<SolvedAcCredential> lockByMemberId(@Param("memberId") Long memberId);
}
