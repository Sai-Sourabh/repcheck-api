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

    private static Direction v2(double w0, int r0, double w1, int r1, boolean toppedOut) {
        return ProgressJudge.judgeV2(new TopSet(w0, r0), new TopSet(w1, r1), new HashMap<>(), toppedOut);
    }

    @Test
    void v2MovingUpAfterTwelvesIsNeverASlipFromSixReps() {
        // What the app asks for: 12 on every set, then more weight for 6 or more.
        assertThat(v2(50, 12, 52.5, 6, true)).isEqualTo(Direction.SAME);
        assertThat(v2(50, 12, 52.5, 10, true)).isEqualTo(Direction.SAME);
        assertThat(v2(50, 12, 52.5, 11, true)).isEqualTo(Direction.UP);
        assertThat(v2(50, 13, 55, 12, true)).isEqualTo(Direction.UP);
        // Too heavy, or the sets had not all reached 12: judged as usual.
        assertThat(v2(50, 12, 52.5, 5, true)).isEqualTo(Direction.DOWN);
        assertThat(v2(50, 12, 52.5, 6, false)).isEqualTo(Direction.DOWN);
        // Fewer reps than an earlier day at that weight is still a hold; more is progress.
        Map<Long, Integer> history = new HashMap<>();
        history.put(ProgressJudge.grams(52.5), 8);
        assertThat(ProgressJudge.judgeV2(new TopSet(50, 12), new TopSet(52.5, 6), history, true)).isEqualTo(Direction.SAME);
        assertThat(ProgressJudge.judgeV2(new TopSet(50, 12), new TopSet(52.5, 9), history, true)).isEqualTo(Direction.UP);
    }

    @Test
    void v2UsesAFivePercentBandAboveTwelveReps() {
        assertThat(v2(50, 13, 55, 12, false)).isEqualTo(Direction.UP); // +7.4%
        assertThat(v2(50, 13, 52.5, 12, false)).isEqualTo(Direction.SAME); // +2.6%
        assertThat(v2(50, 13, 45, 15, false)).isEqualTo(Direction.DOWN); // -5.8%
    }

    @Test
    void v2KeepsTheOtherRules() {
        assertThat(v2(35, 10, 35, 11, false)).isEqualTo(Direction.UP);
        assertThat(v2(35, 12, 35, 11, true)).isEqualTo(Direction.SAME);
        assertThat(v2(80, 5, 85, 5, false)).isEqualTo(Direction.UP);
        assertThat(v2(40, 8, 35, 7, false)).isEqualTo(Direction.DOWN);
        assertThat(v2(40, 7, 35, 12, false)).isEqualTo(Direction.SAME);
        assertThat(v2(40, 7, 35, 10, false)).isEqualTo(Direction.DOWN);
        assertThat(ProgressJudge.judgeV2(null, new TopSet(40, 7), null, false)).isEqualTo(Direction.NEW);
    }

    private static Direction v3(double w0, int r0, double w1, int r1) {
        return ProgressJudge.judgeV3(new TopSet(w0, r0), new TopSet(w1, r1), new HashMap<>(), false);
    }

    @Test
    void v3LoweringOneStepFromUnderSixRepsIsAHoldAtWorst() {
        assertThat(v3(20, 5, 17.5, 6)).isEqualTo(Direction.SAME);
        assertThat(v3(10, 5, 8, 6)).isEqualTo(Direction.SAME);
        assertThat(v3(50, 5, 47.5, 9)).isEqualTo(Direction.UP);
        // More than one step, still under 6 reps, or not too heavy to begin with: judged as usual.
        assertThat(v3(20, 5, 15, 6)).isEqualTo(Direction.DOWN);
        assertThat(v3(20, 5, 17.5, 5)).isEqualTo(Direction.DOWN);
        assertThat(v3(20, 8, 17.5, 8)).isEqualTo(Direction.DOWN);
        assertThat(ProgressJudge.judgeV3(null, new TopSet(20, 5), null, false)).isEqualTo(Direction.NEW);
    }
}
