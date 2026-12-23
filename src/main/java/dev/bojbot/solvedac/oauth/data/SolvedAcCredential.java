package dev.bojbot.solvedac.oauth.data;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 멤버의 solved.ac 사용자 토큰. 토큰 값은 암호화해서 둔다(TokenCipher). */
@Getter
@Entity
@Table(name = "solvedac_credential")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SolvedAcCredential {

    public enum Status { ACTIVE, REVOKED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long memberId;

    @Column(nullable = false, length = 2000)
    private String accessTokenEnc;

    @Column(length = 2000)
    private String refreshTokenEnc;

    @Column(nullable = false)
    private Instant expiresAt;

    @Column(length = 200)
    private String scope;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(length = 200)
    private String revokedReason;

    @Column(nullable = false)
    private int refreshCount;

    @Column(nullable = false)
    private Instant updatedAt;

    public static SolvedAcCredential issue(Long memberId, String accessTokenEnc, String refreshTokenEnc,
                                           Instant expiresAt, String scope, Instant now) {
        SolvedAcCredential c = new SolvedAcCredential();
        c.memberId = memberId;
        c.replace(accessTokenEnc, refreshTokenEnc, expiresAt, scope, now);
        c.refreshCount = 0;
        return c;
    }

    /** 새로 받은 토큰으로 바꾼다. refresh token은 한 번 쓰면 새 것으로 바뀌므로 같이 바꾼다. */
    public void replace(String accessTokenEnc, String refreshTokenEnc, Instant expiresAt, String scope, Instant now) {
        this.accessTokenEnc = accessTokenEnc;
        if (refreshTokenEnc != null) {
            this.refreshTokenEnc = refreshTokenEnc;
        }
        this.expiresAt = expiresAt;
        this.scope = scope;
        this.status = Status.ACTIVE;
        this.revokedReason = null;
        this.updatedAt = now;
    }

    public void refreshed(String accessTokenEnc, String refreshTokenEnc, Instant expiresAt, String scope, Instant now) {
        replace(accessTokenEnc, refreshTokenEnc, expiresAt, scope, now);
        refreshCount++;
    }

    public void revoke(String reason, Instant now) {
        status = Status.REVOKED;
        revokedReason = reason == null ? null : reason.substring(0, Math.min(reason.length(), 200));
        updatedAt = now;
    }

    public boolean active() {
        return status == Status.ACTIVE;
    }
}
