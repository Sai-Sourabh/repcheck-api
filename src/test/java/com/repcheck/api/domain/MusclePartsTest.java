package com.repcheck.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MusclePartsTest {

    private static Map<String, Double> parts(Object... kv) {
        Map<String, Double> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
        }
        return m;
    }

    @Test
    void namesThePartFromTheExercise() {
        assertThat(MuscleParts.partOf("CHEST", "Incline Dumbbell Press")).isEqualTo("UPPER");
        assertThat(MuscleParts.partOf("BACK", "Lat Pulldown")).isEqualTo("LATS");
        assertThat(MuscleParts.partOf("BACK", "Seated Cable Row")).isEqualTo("UPPER");
        assertThat(MuscleParts.partOf("TRICEPS", "Overhead Cable Extension")).isEqualTo("LONG");
        assertThat(MuscleParts.partOf("HAMSTRINGS", "Romanian Deadlift")).isEqualTo("HINGE");
        assertThat(MuscleParts.partOf("QUADS", "Leg Extension")).isEqualTo("EXTENSION");
    }

    @Test
    void pointsOutAMissingPart() {
        assertThat(MuscleParts.note("CHEST", 8, parts("MAIN", 8))).isEqualTo("Upper chest needs incline work");
        assertThat(MuscleParts.note("BACK", 10, parts("UPPER", 10))).isEqualTo("Lats need pulldowns or pull-ups");
        assertThat(MuscleParts.note("CHEST", 8, parts("MAIN", 4, "UPPER", 4))).isNull();
    }

    @Test
    void staysQuietWithTooFewSets() {
        assertThat(MuscleParts.note("CHEST", 2, parts("MAIN", 2))).isNull();
    }

    @Test
    void shoulderNoteNamesTheHead() {
        assertThat(MuscleParts.shoulderNote(new double[] {6, 2, 6})).isEqualTo("Side delts need more direct work");
        assertThat(MuscleParts.shoulderNote(new double[] {6, 30, 8})).isEqualTo("Too much side delt work");
        assertThat(MuscleParts.shoulderNote(new double[] {10, 12, 8})).isNull();
    }
}
