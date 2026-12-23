package dev.bojbot.solve.data.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "solve_record")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SolveRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    /** solved.ac 이벤트 id. 같은 풀이를 두 번 저장하지 않게 유니크. */
    @Column(nullable = false, unique = true)
    private Long eventId;

    @Column(nullable = false)
    private Integer problemId;

    @Column(nullable = false)
    private Integer level;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private Instant solvedAt;

    public SolveRecord(Long memberId, Long eventId, Integer problemId, Integer level, String title, Instant solvedAt) {
        this.memberId = memberId;
        this.eventId = eventId;
        this.problemId = problemId;
        this.level = level;
        this.title = title;
        this.solvedAt = solvedAt;
    }
}
