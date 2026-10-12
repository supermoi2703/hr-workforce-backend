package com.hrmworkforce.backend.modules.auth.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RefreshTokenCodecTest {

    private final RefreshTokenCodec codec = new RefreshTokenCodec();

    @Test
    void generatesUrlSafe256BitTokens() {
        String first = codec.generate();
        String second = codec.generate();

        assertThat(first).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void hashIsDeterministicSha256Hex() {
        String token = codec.generate();

        assertThat(codec.hash(token)).hasSize(64).matches("[0-9a-f]+").isEqualTo(codec.hash(token));
        assertThat(codec.hash(token)).isNotEqualTo(codec.hash(codec.generate()));
    }
}
