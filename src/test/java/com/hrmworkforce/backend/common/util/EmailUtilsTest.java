package com.hrmworkforce.backend.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EmailUtilsTest {

    @Test
    void normalizeTrimsAndLowercases() {
        assertThat(EmailUtils.normalize("  Nguyen.Van@Gmail.COM ")).isEqualTo("nguyen.van@gmail.com");
    }

    @Test
    void normalizeKeepsNull() {
        assertThat(EmailUtils.normalize(null)).isNull();
    }

    @Test
    void maskHidesTheLocalPart() {
        assertThat(EmailUtils.mask("nguyen.van@gmail.com")).isEqualTo("n***@gmail.com");
        assertThat(EmailUtils.mask("a@b.vn")).isEqualTo("a***@b.vn");
    }

    @Test
    void maskHandlesInvalidValues() {
        assertThat(EmailUtils.mask(null)).isEqualTo("***");
        assertThat(EmailUtils.mask("")).isEqualTo("***");
        assertThat(EmailUtils.mask("no-at-sign")).isEqualTo("***");
        assertThat(EmailUtils.mask("@domain.com")).isEqualTo("***");
    }
}
