package com.repcheck.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.repcheck.api.domain.ProgressionRuleEngine.Action;
import com.repcheck.api.domain.ProgressionRuleEngine.Recommendation;
import com.repcheck.api.domain.VolumeLandmarks.Landmarks;
import org.junit.jupiter.api.Test;

class ProgressionRuleEngineV2Test {

    private static final Landmarks CHEST = new Landmarks(8, 16, 22);

    @Test
    void risingLiftsKeepTheVolume() {
        assertThat(ProgressionRuleEngine.recommendV2(CHEST, 12, 2.5, null).action()).isEqualTo(Action.MAINTAIN);
    }

    @Test
    void flatLiftsWithRoomAddOneOrTwoSets() {
        Recommendation r = ProgressionRuleEngine.recommendV2(CHEST, 12, 0.0, null);
        assertThat(r.action()).isEqualTo(Action.INCREASE);
        assertThat(r.suggestedSets()).isEqualTo(13);
        assertThat(ProgressionRuleEngine.recommendV2(CHEST, 15, 0.0, null).suggestedSets()).isEqualTo(17);
    }

    @Test
    void smallDipIsNoise() {
        assertThat(ProgressionRuleEngine.recommendV2(CHEST, 18, -2.0, null).action()).isNotEqualTo(Action.DELOAD);
    }

    @Test
    void realDropAtHighVolumeDeloads() {
        Recommendation r = ProgressionRuleEngine.recommendV2(CHEST, 18, -4.0, null);
        assertThat(r.action()).isEqualTo(Action.DELOAD);
        assertThat(r.suggestedSets()).isEqualTo(11);
    }

    @Test
    void shouldersAreJudgedPerHead() {
        // Lateral raises 4-5 days a week (12 sets), presses 6 + half of 12 bench sets = 12 front, face pulls 4 + half of 10 rows = 9 rear.
        double[] heads = new double[] {12, 12, 9};
        Recommendation r = ProgressionRuleEngine.recommendShouldersV2(33, heads, 2.0, null);
        // 33 shoulder sets would be over the old 22-set ceiling; per head everything is in range.
        assertThat(r.action()).isEqualTo(Action.MAINTAIN);
        assertThat(r.suggestedSets()).isEqualTo(33);
    }

    @Test
    void anOverloadedHeadDeloadsShoulders() {
        double[] heads = new double[] {6, 30, 8};
        Recommendation r = ProgressionRuleEngine.recommendShouldersV2(44, heads, 0.0, null);
        assertThat(r.action()).isEqualTo(Action.DELOAD);
        assertThat(r.reason()).contains("side delts");
        assertThat(r.suggestedSets()).isEqualTo(34);
    }

    @Test
    void aNeglectedHeadAsksForAFewSets() {
        double[] heads = new double[] {10, 0, 6};
        Recommendation r = ProgressionRuleEngine.recommendShouldersV2(16, heads, 0.0, null);
        assertThat(r.action()).isEqualTo(Action.INCREASE);
        assertThat(r.reason()).contains("side delts");
        assertThat(r.suggestedSets()).isEqualTo(19);
    }

    @Test
    void headsMatchExerciseNames() {
        assertThat(DeltHeads.primary("Dumbbell Lateral Raise")).isEqualTo(DeltHeads.Head.SIDE);
        assertThat(DeltHeads.primary("Cable Lateral Raise")).isEqualTo(DeltHeads.Head.SIDE);
        assertThat(DeltHeads.primary("Face Pull")).isEqualTo(DeltHeads.Head.REAR);
        assertThat(DeltHeads.primary("Reverse Pec Deck")).isEqualTo(DeltHeads.Head.REAR);
        assertThat(DeltHeads.primary("Pin-Loaded Shoulder Press")).isEqualTo(DeltHeads.Head.FRONT);
        assertThat(DeltHeads.secondary("PULL")).isEqualTo(DeltHeads.Head.REAR);
        assertThat(DeltHeads.secondary("PUSH")).isEqualTo(DeltHeads.Head.FRONT);
    }
}
