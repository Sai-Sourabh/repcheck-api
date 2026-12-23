package com.repcheck.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.repcheck.api.domain.OneRMCalculator.Direction;
import com.repcheck.api.domain.ProgressJudge.CleanSet;
import com.repcheck.api.domain.ProgressJudge.Session;
import com.repcheck.api.domain.ProgressJudge.Verdict;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProgressJudgeV4Test {

    private static final LocalDate START = LocalDate.of(2026, 1, 5);

    /** One set of the given reps every {@code gapDays} days, all at one weight. */
    private static List<Session> every(int gapDays, double weightKg, int... reps) {
        List<Session> sessions = new ArrayList<>();
        for (int i = 0; i < reps.length; i++) {
            sessions.add(new Session(START.plusDays((long) i * gapDays), List.of(new CleanSet(weightKg, reps[i], 0))));
        }
        return sessions;
    }

    private static List<Direction> colours(List<Session> sessions) {
        return ProgressJudge.judgeV4(sessions).stream().map(Verdict::direction).toList();
    }

    @Test
    void aBeginnerTurnsYellowAfterThreeWeeksWhateverTheFrequency() {
        // Once a week: the third session without a best.
        List<Direction> once = colours(every(7, 60, 6, 7, 8, 9, 10, 10, 10, 10));
        assertThat(once.subList(4, 8)).containsExactly(Direction.UP, Direction.SAME, Direction.SAME, Direction.HOLD);
        // Every third day: the seventh, which is the first one 3 weeks after the best.
        List<Direction> often = colours(every(3, 60, 6, 7, 8, 9, 10, 10, 10, 10, 10, 10, 10, 10));
        assertThat(often.subList(5, 11)).containsOnly(Direction.SAME);
        assertThat(often.get(11)).isEqualTo(Direction.HOLD);
    }

    @Test
    void redNeedsTwoSessionsInARow() {
        assertThat(colours(every(4, 80, 10, 10, 9, 7, 9))).doesNotContain(Direction.DOWN);
        assertThat(colours(every(4, 80, 10, 10, 9, 7, 7)).get(4)).isEqualTo(Direction.DOWN);
    }

    @Test
    void theLimitFollowsTheLiftsOwnPace() {
        assertThat(ProgressJudge.limitDays(List.of(3L, 3L))).isEqualTo(42);
        assertThat(ProgressJudge.limitDays(List.of(3L, 3L, 4L))).isEqualTo(21);
        assertThat(ProgressJudge.limitDays(List.of(14L, 21L, 28L))).isEqualTo(42);
        assertThat(ProgressJudge.limitDays(List.of(70L, 70L, 70L))).isEqualTo(84);
    }

    private static Session one(int day, double weightKg, int reps) {
        return new Session(START.plusDays(day), List.of(new CleanSet(weightKg, reps, 0)));
    }

    @Test
    void goingLighterForMoreRepsIsNoBestUnlessTheSetIsStronger() {
        List<Session> lighter = List.of(one(0, 55, 10), one(11, 50, 12));
        assertThat(ProgressJudge.judgeV4(lighter).get(1).direction()).isEqualTo(Direction.UP);
        assertThat(ProgressJudge.judgeV5(lighter).get(1).direction()).isEqualTo(Direction.SAME);
        assertThat(ProgressJudge.judgeV5(List.of(one(0, 82.5, 5), one(4, 80, 8))).get(1).direction()).isEqualTo(Direction.UP);
        // Heavy and light days: more than last time at that weight still counts.
        assertThat(ProgressJudge.judgeV5(List.of(one(0, 100, 5), one(4, 80, 10), one(8, 100, 5), one(12, 80, 11)))
                .get(3).direction()).isEqualTo(Direction.UP);
    }

    /** 80 made-up histories (breaks, light weeks, bodyweight, holds) judged by the web app's judgeV4 and judgeV5. */
    @Test
    void agreesWithTheWebApp() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/judge-v4-cases.json")) {
            JsonNode chains = new ObjectMapper().readTree(in);
            assertThat(chains.size()).isEqualTo(80);
            JsonNode fives = new ObjectMapper().readTree(getClass().getResourceAsStream("/judge-v5-cases.json"));
            for (int c = 0; c < chains.size(); c++) {
                JsonNode chain = chains.get(c);
                List<Session> sessions = new ArrayList<>();
                for (JsonNode session : chain.get("sessions")) {
                    List<CleanSet> sets = new ArrayList<>();
                    session.get("sets").forEach(s -> sets.add(new CleanSet(s.get("weightKg").asDouble(),
                            s.get("reps").asInt(), s.path("holdSeconds").asInt(0))));
                    sessions.add(new Session(LocalDate.parse(session.get("date").asText()), sets));
                }
                agrees(c, ProgressJudge.judgeV4(sessions), chain);
                agrees(c, ProgressJudge.judgeV5(sessions), fives.get(c));
            }
        }
    }

    private static void agrees(int chain, List<Verdict> verdicts, JsonNode expected) {
        assertThat(expected.get("directions").size()).isEqualTo(verdicts.size());
        for (int i = 0; i < verdicts.size(); i++) {
            JsonNode count = expected.get("sessionsSinceBest").get(i);
            assertThat(verdicts.get(i)).as("chain %d, session %d", chain, i).isEqualTo(new Verdict(
                    Direction.valueOf(expected.get("directions").get(i).asText()), count.isNull() ? null : count.asInt()));
        }
    }
}
