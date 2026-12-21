package com.repcheck.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.repcheck.api.domain.OneRMCalculator.Direction;
import com.repcheck.api.domain.ProgressJudge.TopSet;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProgressJudgeTest {

    private static Direction judge(double w0, int r0, double w1, int r1) {
        return ProgressJudge.judge(new TopSet(w0, r0), new TopSet(w1, r1), new HashMap<>());
    }

    @Test
    void sameWeightCountsCleanReps() {
        assertThat(judge(35, 10, 35, 12)).isEqualTo(Direction.UP);
        assertThat(judge(35, 10, 35, 11)).isEqualTo(Direction.UP);
        assertThat(judge(35, 10, 35, 10)).isEqualTo(Direction.SAME);
        assertThat(judge(35, 10, 35, 9)).isEqualTo(Direction.SAME);
        assertThat(judge(35, 10, 35, 8)).isEqualTo(Direction.DOWN);
    }

    @Test
    void heavierWithAsManyRepsIsProgress() {
        assertThat(judge(80, 5, 85, 5)).isEqualTo(Direction.UP);
        assertThat(judge(35, 12, 40, 12)).isEqualTo(Direction.UP);
    }

    @Test
    void lighterWithFewerRepsIsASlip() {
        assertThat(judge(40, 8, 35, 7)).isEqualTo(Direction.DOWN);
    }

    @Test
    void lighterForMoreRepsIsAHoldWithinTheBand() {
        // 40x7 (e1RM 49.33) -> 35x12 (49.0): -0.7%, inside the 4% band for 11-12 reps
        assertThat(judge(40, 7, 35, 12)).isEqualTo(Direction.SAME);
        // 40x7 -> 35x10 (46.67): -5.4%, outside the 2.5% band
        assertThat(judge(40, 7, 35, 10)).isEqualTo(Direction.DOWN);
    }

    @Test
    void heavierForFewerRepsUsesTheBand() {
        // 35x12 (49.0) -> 40x7 (49.33): +0.7%, a hold; 40x8 (50.67): +3.4%, still inside 4%
        assertThat(judge(35, 12, 40, 7)).isEqualTo(Direction.SAME);
        assertThat(judge(35, 10, 40, 8)).isEqualTo(Direction.UP);
    }

    @Test
    void highRepSetsAreNotComparedByEstimate() {
        assertThat(judge(20, 20, 25, 14)).isEqualTo(Direction.SAME);
    }

    @Test
    void comparesWithTheLastTimeAtTheSameWeight() {
        Map<Long, Integer> history = new HashMap<>();
        history.put(ProgressJudge.grams(35), 10);
        // 35x10 earlier, then 40x7 last session, now 35x12: two more reps at 35 kg
        assertThat(ProgressJudge.judge(new TopSet(40, 7), new TopSet(35, 12), history)).isEqualTo(Direction.UP);
    }

    @Test
    void firstSessionIsNew() {
        assertThat(ProgressJudge.judge(null, new TopSet(40, 7), new HashMap<>())).isEqualTo(Direction.NEW);
    }
}
