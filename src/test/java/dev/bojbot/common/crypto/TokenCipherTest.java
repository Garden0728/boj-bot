package dev.bojbot.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class TokenCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void 암호화한_값을_되돌린다_같은_값도_매번_다르게_암호화된다() {
        TokenCipher cipher = new TokenCipher(KEY);
        String a = cipher.encrypt("access-token");
        String b = cipher.encrypt("access-token");
        assertThat(a).isNotEqualTo(b).doesNotContain("access-token");
        assertThat(cipher.decrypt(a)).isEqualTo("access-token");
    }

    @Test
    void 값이_바뀌거나_키가_다르면_복호화하지_않는다() {
        TokenCipher cipher = new TokenCipher(KEY);
        byte[] raw = Base64.getDecoder().decode(cipher.encrypt("access-token"));
        raw[raw.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(Base64.getEncoder().encodeToString(raw)))
                .isInstanceOf(IllegalStateException.class);
        byte[] other = new byte[32];
        other[0] = 1;
        TokenCipher otherCipher = new TokenCipher(Base64.getEncoder().encodeToString(other));
        assertThatThrownBy(() -> otherCipher.decrypt(cipher.encrypt("x"))).isInstanceOf(IllegalStateException.class);
    }
}
