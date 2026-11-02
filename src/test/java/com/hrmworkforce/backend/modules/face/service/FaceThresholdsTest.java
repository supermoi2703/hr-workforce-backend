package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.modules.face.enums.MatchLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

class FaceThresholdsTest {

    private final FaceThresholds thresholds = new FaceThresholds(0.45, 0.30, 0.08, 0.40);

    @Test
    void oneToOneUsesOnlyTheScore() {
        assertThat(thresholds.levelOf(0.45)).isEqualTo(MatchLevel.HIGH);
        assertThat(thresholds.levelOf(0.4499)).isEqualTo(MatchLevel.MEDIUM);
        assertThat(thresholds.levelOf(0.30)).isEqualTo(MatchLevel.MEDIUM);
        assertThat(thresholds.levelOf(0.2999)).isEqualTo(MatchLevel.LOW);
    }

    @Test
    void kioskDowngradesAHighScoreThatIsTooCloseToTheRunnerUp() {
        assertThat(thresholds.levelOf(0.70, 0.20)).isEqualTo(MatchLevel.HIGH);
        // Hai người gần như bằng điểm: không chắc là ai → hỏi lại.
        assertThat(thresholds.levelOf(0.70, 0.65)).isEqualTo(MatchLevel.MEDIUM);
        assertThat(thresholds.levelOf(0.20, -1)).isEqualTo(MatchLevel.LOW);
    }

    @Test
    void cosineOfUnitVectors() {
        float[] a = {1, 0};
        float[] b = {0.6f, 0.8f};
        assertThat(FaceMath.cosine(a, b)).isEqualTo(0.6, offset(1e-6));
        assertThat(FaceMath.bestScore(a, List.of(new float[]{0, 1}, b))).isEqualTo(0.6,
                offset(1e-6));
    }
}
