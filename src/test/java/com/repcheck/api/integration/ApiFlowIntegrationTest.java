package com.repcheck.api.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Walks the whole API against a real PostgreSQL (the docker-compose one locally,
 * a service container in CI). Skipped unless REPCHECK_IT=true so a plain
 * "mvnw test" works without a database.
 */
@SpringBootTest(properties = {"app.admin.username=boss", "app.admin.password=admin-pass-123"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "REPCHECK_IT", matches = "true")
class ApiFlowIntegrationTest {

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    private com.repcheck.api.job.RejudgeOnStart rejudge;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private Clock clock;

    private String token;

    @Test
    void fullUserJourney() throws Exception {
        LocalDate today = LocalDate.now(clock);

        // --- auth
        mvc.perform(get("/api/exercises")).andExpect(status().isUnauthorized());
        String email = "it-" + UUID.randomUUID() + "@repcheck.test";
        JsonNode auth = send(post("/api/auth/register"),
                Map.of("email", email, "password", "password123", "displayName", "IT User"), 201);
        token = auth.get("token").asText();
        assertThat(auth.get("user").get("email").asText()).isEqualTo(email);
        send(post("/api/auth/register"),
                Map.of("email", email, "password", "password123", "displayName", "Dup"), 409);
        send(post("/api/auth/login"), Map.of("email", email, "password", "wrong-password"), 401);
        assertThat(send(post("/api/auth/login"), Map.of("email", email, "password", "password123"), 200)
                .get("token").asText()).isNotBlank();
        // --- no email key on this server: sign-up works at once, and says a reset is not possible
        assertThat(send(get("/api/auth/options"), null, 200).get("emailCodes").asBoolean()).isFalse();
        JsonNode direct = send(post("/api/auth/signup"),
                Map.of("email", "s-" + email, "password", "password123", "displayName", "No Code"), 202);
        assertThat(direct.get("codeSent").asBoolean()).isFalse();
        assertThat(direct.get("session").get("token").asText()).isNotBlank();
        send(post("/api/auth/password/forgot"), Map.of("email", email), 501);
        send(post("/api/auth/register"), Map.of("email", "nope", "password", "x", "displayName", ""), 400);

        // --- gender: null (and present) for accounts that were never asked, set later or at sign-up, checked
        assertThat(auth.get("user").has("gender")).isTrue();
        assertThat(auth.get("user").get("gender").isNull()).isTrue();
        assertThat(send(patch("/api/users/me"), Map.of("gender", "NON_BINARY"), 200).get("gender").asText()).isEqualTo("NON_BINARY");
        assertThat(send(patch("/api/users/me"), Map.of("weeklyWorkoutGoal", 3), 200).get("gender").asText()).isEqualTo("NON_BINARY");
        assertThat(send(get("/api/users/me"), null, 200).get("gender").asText()).isEqualTo("NON_BINARY");
        send(patch("/api/users/me"), Map.of("gender", "nope"), 400);
        assertThat(send(post("/api/auth/register"), Map.of("email", "f-" + email, "password", "password123",
                "displayName", "IT Two", "gender", "FEMALE"), 201).get("user").get("gender").asText()).isEqualTo("FEMALE");

        // --- exercises
        JsonNode exercises = send(get("/api/exercises"), null, 200);
        assertThat(exercises.size()).isGreaterThanOrEqualTo(180);
        JsonNode horizontalPress = null;
        for (JsonNode e : exercises) {
            if ("Plate-Loaded Horizontal Chest Press".equals(e.get("name").asText())) {
                horizontalPress = e;
            }
            assertThat(e.get("name").asText()).isNotEqualTo("Machine Chest Press");
        }
        assertThat(horizontalPress).isNotNull();
        assertThat(horizontalPress.get("equipment").asText()).isEqualTo("PLATE_LOADED");
        String bench = idByName(exercises, "Barbell Bench Press");
        String squat = idByName(exercises, "Back Squat");
        assertThat(send(get("/api/exercises?muscle=chest&q=bench"), null, 200).size()).isGreaterThanOrEqualTo(3);
        JsonNode custom = send(post("/api/exercises"), Map.of("name", "Landmine Press", "muscleGroup", "shoulders",
                "secondaryMuscles", List.of("TRICEPS"), "equipment", "barbell", "category", "push"), 201);
        assertThat(custom.get("custom").asBoolean()).isTrue();
        send(post("/api/exercises"), Map.of("name", "Bad", "muscleGroup", "NECK",
                "equipment", "x", "category", "PUSH"), 400);

        // --- workouts and the arrow chain
        JsonNode first = send(post("/api/workouts"), workout(today.minusDays(10), "Push A",
                set(bench, 80, 5), set(bench, 80, 5), set(bench, 80, 5), set(squat, 100, 5)), 201);
        assertThat(block(first, bench).get("deltaDirection").asText()).isEqualTo("NEW");
        assertThat(first.get("totalVolumeKg").asDouble()).isEqualTo(80 * 5 * 3 + 100 * 5);
        assertThat(first.get("exercises").get(0).get("exerciseName").asText()).isEqualTo("Barbell Bench Press");

        JsonNode second = send(post("/api/workouts"), workout(today.minusDays(3), "Push B",
                set(bench, 85, 5), set(bench, 85, 5)), 201);
        assertThat(block(second, bench).get("deltaDirection").asText()).isEqualTo("UP");
        assertThat(block(second, bench).get("pr").asBoolean()).isTrue();
        // 80x5 -> 93.33 est. 1RM, 85x5 -> 99.17: +6.26%
        assertThat(block(second, bench).get("deltaPct").asDouble()).isEqualTo(6.26);

        // Back-fill an older, heavier session: the chain must be re-derived.
        JsonNode old = send(post("/api/workouts"), workout(today.minusDays(20), "Old",
                set(bench, 100, 5)), 201);
        JsonNode secondAgain = send(get("/api/workouts/" + second.get("id").asText()), null, 200);
        // 100 kg x 5 came first, so neither lighter session is a best any more, and nothing is red after one heavy day.
        assertThat(block(secondAgain, bench).get("deltaDirection").asText()).isEqualTo("SAME");
        assertThat(block(secondAgain, bench).get("sessionsSinceBest").asInt()).isEqualTo(2);
        assertThat(block(secondAgain, bench).get("pr").asBoolean()).isFalse();
        JsonNode firstAgain = send(get("/api/workouts/" + first.get("id").asText()), null, 200);
        assertThat(block(firstAgain, bench).get("deltaDirection").asText()).isEqualTo("SAME");

        send(post("/api/workouts"), workout(today.plusDays(1), "Future", set(bench, 50, 5)), 400);
        send(post("/api/workouts"), Map.of("sets", List.of()), 400);

        JsonNode page = send(get("/api/workouts?page=0&size=2"), null, 200);
        assertThat(page.get("total").asInt()).isEqualTo(3);
        assertThat(page.get("items").size()).isEqualTo(2);
        assertThat(page.get("items").get(0).get("name").asText()).isEqualTo("Push B");
        assertThat(page.get("items").get(0).get("upCount").asInt()).isZero();
        int muscleSets = 0;
        for (JsonNode n : page.get("items").get(0).get("setsByMuscle")) {
            muscleSets += n.asInt();
        }
        assertThat(muscleSets).isPositive().isEqualTo(page.get("items").get(0).get("setCount").asInt());
        assertThat(page.get("items").get(0).get("setsByMuscle").get("CHEST").asInt()).isPositive();

        JsonNode previous = send(get("/api/workouts/previous?exerciseIds=" + bench + "," + squat), null, 200);
        assertThat(previous.size()).isEqualTo(2);
        assertThat(previous.get(0).get("sets").size()).isEqualTo(2);

        // --- analytics
        JsonNode lifts = send(get("/api/analytics/lifts"), null, 200);
        assertThat(lifts.size()).isEqualTo(2);
        assertThat(lifts.get(0).get("exerciseName").asText()).isEqualTo("Barbell Bench Press");
        assertThat(lifts.get(0).get("deltaDirection").asText()).isEqualTo("SAME");
        assertThat(lifts.get(0).get("sessionsSinceBest").asInt()).isEqualTo(2);
        assertThat(lifts.get(0).get("trend").size()).isEqualTo(3);
        JsonNode recent = lifts.get(0).get("recent");
        assertThat(recent.size()).isEqualTo(3);
        assertThat(recent.get(0).get("sessionDate").asText()).isLessThan(recent.get(2).get("sessionDate").asText());
        assertThat(recent.get(2).get("sessionDate").asText()).isEqualTo(lifts.get(0).get("sessionDate").asText());
        assertThat(recent.get(2).get("reps").asInt()).isPositive();

        assertThat(send(get("/api/analytics/exercises/" + bench + "/history"), null, 200).size()).isEqualTo(3);

        JsonNode volume = send(get("/api/analytics/volume?date=" + today.minusDays(3)), null, 200);
        assertThat(volume.get("muscles").size()).isEqualTo(10);
        JsonNode chest = muscle(volume, "CHEST");
        assertThat(chest.get("totalSets").asDouble()).isEqualTo(2.0);
        assertThat(chest.get("mev").asInt()).isEqualTo(8);
        assertThat(chest.get("recommendation").asText()).isIn("INCREASE", "DELOAD");
        assertThat(muscle(volume, "TRICEPS").get("totalSets").asDouble()).isEqualTo(1.0);

        JsonNode fatigue = send(get("/api/analytics/fatigue?days=30"), null, 200);
        JsonNode points = fatigue.get("points");
        assertThat(points.size()).isEqualTo(21);
        assertThat(points.get(points.size() - 1).get("date").asText()).isEqualTo(today.toString());
        assertThat(fatigue.get("status").asText()).isNotBlank();

        assertThat(send(get("/api/analytics/heatmap"), null, 200).size()).isEqualTo(3);
        JsonNode balance = send(get("/api/analytics/balance"), null, 200);
        assertThat(balance.get("pushSets").asDouble()).isEqualTo(6.0);
        assertThat(balance.get("legSets").asDouble()).isEqualTo(1.0);
        JsonNode prs = send(get("/api/analytics/prs"), null, 200);
        assertThat(prs.size()).isEqualTo(2);

        // --- delete re-derives everything
        mvc.perform(auth(delete("/api/workouts/" + old.get("id").asText()))).andExpect(status().isNoContent());
        secondAgain = send(get("/api/workouts/" + second.get("id").asText()), null, 200);
        assertThat(block(secondAgain, bench).get("pr").asBoolean()).isTrue();
        assertThat(send(get("/api/analytics/fatigue?days=30"), null, 200).get("points").size()).isEqualTo(11);
        send(get("/api/workouts/" + old.get("id").asText()), null, 404);

        // --- templates
        Map<String, Object> templateBody = new LinkedHashMap<>();
        templateBody.put("name", "PPL");
        templateBody.put("splitType", "PPL");
        templateBody.put("days", List.of(
                Map.of("name", "Push", "focus", List.of("push"), "exercises", List.of(
                        Map.of("exerciseId", bench, "targetSets", 3, "targetReps", 8))),
                Map.of("name", "Shoulders & Quads", "focus", List.of("SHOULDERS", "quads", "QUADS"), "exercises", List.of(
                        Map.of("exerciseId", squat, "targetSets", 4, "targetReps", 6)))));
        JsonNode template = send(post("/api/templates"), templateBody, 201);
        String templateId = template.get("id").asText();
        // Focus is normalised to upper case and de-duplicated.
        assertThat(template.get("days").get(0).get("focus").get(0).asText()).isEqualTo("PUSH");
        assertThat(template.get("days").get(1).get("focus").size()).isEqualTo(2);
        assertThat(template.get("days").get(1).get("focus").get(1).asText()).isEqualTo("QUADS");
        Map<String, Object> badFocus = new LinkedHashMap<>(templateBody);
        badFocus.put("days", List.of(Map.of("name", "Neck", "focus", List.of("NECK"), "exercises", List.of())));
        send(post("/api/templates"), badFocus, 400);
        assertThat(template.get("days").get(0).get("exercises").get(0).get("exerciseName").asText())
                .isEqualTo("Barbell Bench Press");
        templateBody.put("name", "PPL v2");
        assertThat(send(put("/api/templates/" + templateId), templateBody, 200).get("name").asText())
                .isEqualTo("PPL v2");
        assertThat(send(get("/api/templates"), null, 200).size()).isEqualTo(1);
        assertThat(send(get("/api/templates/" + templateId), null, 200).get("days").size()).isEqualTo(2);
        Map<String, Object> noFocus = new LinkedHashMap<>();
        noFocus.put("name", "Old client");
        noFocus.put("days", List.of(Map.of("name", "Day 1", "exercises", List.of())));
        JsonNode plain = send(post("/api/templates"), noFocus, 201);
        assertThat(plain.get("days").get(0).get("focus").size()).isZero();
        mvc.perform(auth(delete("/api/templates/" + plain.get("id").asText()))).andExpect(status().isNoContent());
        Map<String, Object> fromTemplate = workout(today, "From template", set(squat, 105, 5));
        fromTemplate.put("templateId", templateId);
        assertThat(send(post("/api/workouts"), fromTemplate, 201).get("templateId").asText()).isEqualTo(templateId);
        mvc.perform(auth(delete("/api/templates/" + templateId))).andExpect(status().isNoContent());
        send(get("/api/templates/" + templateId), null, 404);

        // --- cardio, steps, streaks, body weight, profile
        JsonNode run = send(post("/api/cardio"), Map.of("activityType", "run", "distanceKm", 5.0,
                "durationMinutes", 30, "steps", 6500), 201);
        assertThat(run.get("paceMinPerKm").asDouble()).isEqualTo(6.0);
        send(post("/api/cardio"), Map.of("activityType", "FLY"), 400);
        assertThat(send(get("/api/cardio"), null, 200).size()).isEqualTo(1);
        JsonNode steps = send(get("/api/cardio/steps"), null, 200);
        assertThat(steps.get("totalSteps").asInt()).isEqualTo(6500);
        assertThat(steps.get("days").size()).isEqualTo(7);

        assertThat(send(patch("/api/users/me"), Map.of("weeklyStepsGoal", 5000, "weeklyWorkoutGoal", 1), 200)
                .get("weeklyStepsGoal").asInt()).isEqualTo(5000);
        JsonNode streaks = send(get("/api/streaks"), null, 200);
        assertThat(streaks.get("steps").get("goalMetThisWeek").asBoolean()).isTrue();
        assertThat(streaks.get("steps").get("currentStreak").asInt()).isEqualTo(1);
        assertThat(streaks.get("workout").get("goalMetThisWeek").asBoolean()).isTrue();
        assertThat(streaks.get("workout").get("currentStreak").asInt()).isGreaterThanOrEqualTo(1);
        // Reading twice must not double count.
        assertThat(send(get("/api/streaks"), null, 200)).isEqualTo(streaks);

        send(post("/api/body-weight"), Map.of("weightKg", 78.4), 200);
        send(post("/api/body-weight"), Map.of("weightKg", 78.1), 200);
        assertThat(send(get("/api/body-weight"), null, 200).size()).isEqualTo(1);
        assertThat(send(get("/api/users/me"), null, 200).get("bodyWeightKg").asDouble()).isEqualTo(78.1);

        // --- form check: only clean reps count as progress
        String press = idByName(exercises, "Overhead Press");
        JsonNode clean = send(post("/api/workouts"), workout(today.minusDays(9), "OHP clean",
                set(press, 40, 8)), 201);
        assertThat(block(clean, press).get("formPct").asDouble()).isEqualTo(100.0);
        assertThat(block(clean, press).get("sets").get(0).get("cleanReps").isNull()).isTrue();

        // 45 x 8 with form breaking after rep 5 is credited as 45 x 5 = 52.5 est. 1RM.
        JsonNode sloppy = send(post("/api/workouts"), workout(today.minusDays(6), "OHP heavier",
                formSet(press, 45, 8, 5)), 201);
        JsonNode sloppyBlock = block(sloppy, press);
        assertThat(sloppyBlock.get("bestOneRm").asDouble()).isEqualTo(52.5);
        assertThat(sloppyBlock.get("formPct").asDouble()).isEqualTo(62.5);
        assertThat(sloppyBlock.get("sets").get(0).get("cleanReps").asInt()).isEqualTo(5);
        assertThat(sloppyBlock.get("sets").get(0).get("reps").asInt()).isEqualTo(8);
        // Volume still counts all 8 reps.
        assertThat(sloppy.get("totalVolumeKg").asDouble()).isEqualTo(45 * 8);

        send(post("/api/workouts"), workout(today.minusDays(2), "OHP again", formSet(press, 45, 8, 6)), 201);
        JsonNode pressCard = null;
        for (JsonNode card : send(get("/api/analytics/lifts"), null, 200)) {
            if (press.equals(card.get("exerciseId").asText())) {
                pressCard = card;
            }
        }
        assertThat(pressCard).isNotNull();
        assertThat(pressCard.get("formPct").asDouble()).isEqualTo(75.0);
        assertThat(pressCard.get("bestReps").asInt()).isEqualTo(6);
        assertThat(pressCard.get("formWarning").asText()).contains("Drop back to 40 kg");
        assertThat(pressCard.get("suggestedWeightKg").asDouble()).isEqualTo(40.0);
        JsonNode pressHistory = send(get("/api/analytics/exercises/" + press + "/history"), null, 200);
        assertThat(pressHistory.get(1).get("formPct").asDouble()).isEqualTo(62.5);
        // The top set counts clean reps only: 45 kg for 8 with 5 clean, then 6 clean.
        assertThat(pressHistory.get(1).get("topSetWeightKg").asDouble()).isEqualTo(45.0);
        assertThat(pressHistory.get(1).get("topSetReps").asInt()).isEqualTo(5);
        assertThat(pressCard.get("recent").get(pressCard.get("recent").size() - 1).get("reps").asInt()).isEqualTo(6);
        JsonNode lastTime = send(get("/api/workouts/previous?exerciseIds=" + press), null, 200);
        assertThat(lastTime.get(0).get("sets").get(0).get("cleanReps").asInt()).isEqualTo(6);
        send(post("/api/workouts"), workout(today, "Impossible", formSet(press, 45, 8, 9)), 400);

        // --- bodyweight with a hold: progress is clean reps x seconds held
        String backExtension = idByName(exercises, "Back Extension");
        idByName(exercises, "Ab Crunch Machine");
        JsonNode holdOne = send(post("/api/workouts"), workout(today.minusDays(8), "Back ext",
                holdSet(backExtension, 0, 12, 2)), 201);
        assertThat(block(holdOne, backExtension).get("sets").get(0).get("holdSeconds").asInt()).isEqualTo(2);
        assertThat(block(holdOne, backExtension).get("sets").get(0).get("weightKg").asDouble()).isZero();
        // 12 reps held 3 s (36) beats 12 reps held 2 s (24): +50%.
        JsonNode holdTwo = send(post("/api/workouts"), workout(today.minusDays(1), "Back ext longer",
                holdSet(backExtension, 0, 12, 3)), 201);
        assertThat(block(holdTwo, backExtension).get("deltaDirection").asText()).isEqualTo("UP");
        assertThat(block(holdTwo, backExtension).get("deltaPct").asDouble()).isEqualTo(50.0);
        assertThat(send(get("/api/workouts/previous?exerciseIds=" + backExtension), null, 200)
                .get(0).get("sets").get(0).get("holdSeconds").asInt()).isEqualTo(3);
        send(post("/api/workouts"), workout(today, "Too long", holdSet(backExtension, 0, 1, 4000)), 400);

        // --- grips: each one has its own chain, and sets logged without a grip stay a chain of their own
        String pulldown = idByName(exercises, "Lat Pulldown");
        send(post("/api/workouts"), workout(today.minusDays(9), "Pull old", set(pulldown, 50, 10)), 201);
        JsonNode pullOne = send(post("/api/workouts"), workout(today.minusDays(7), "Pull 1",
                gripSet(pulldown, 55, 10, "BAR_WIDE"), gripSet(pulldown, 55, 10, "BAR_WIDE"),
                gripSet(pulldown, 60, 8, "MAG_CLOSE")), 201);
        assertThat(pullOne.get("exercises").size()).isEqualTo(2);
        assertThat(gripBlock(pullOne, "BAR_WIDE").get("deltaDirection").asText()).isEqualTo("NEW");
        assertThat(gripBlock(pullOne, "BAR_WIDE").get("sets").size()).isEqualTo(2);
        assertThat(gripBlock(pullOne, "MAG_CLOSE").get("deltaDirection").asText()).isEqualTo("NEW");
        // Fewer reps with the bar, more with the MAG: one uncoloured (one bad day is not a slip), one green, though the MAG weight is higher than the bar's.
        JsonNode pullTwo = send(post("/api/workouts"), workout(today.minusDays(2), "Pull 2",
                gripSet(pulldown, 55, 7, "BAR_WIDE"), gripSet(pulldown, 60, 9, "MAG_CLOSE"),
                gripSet(pulldown, 60, 9, "MAG_CLOSE")), 201);
        assertThat(gripBlock(pullTwo, "BAR_WIDE").get("deltaDirection").asText()).isEqualTo("SAME");
        assertThat(gripBlock(pullTwo, "MAG_CLOSE").get("deltaDirection").asText()).isEqualTo("UP");
        assertThat(gripBlock(pullTwo, "MAG_CLOSE").get("pr").asBoolean()).isTrue();
        JsonNode pullPrevious = send(get("/api/workouts/previous?exerciseIds=" + pulldown), null, 200).get(0);
        assertThat(pullPrevious.get("sets").size()).isEqualTo(3);
        assertThat(pullPrevious.get("sets").get(0).get("grip").asText()).isEqualTo("BAR_WIDE");
        assertThat(pullPrevious.get("variants").size()).isEqualTo(3);
        for (JsonNode variant : pullPrevious.get("variants")) {
            if (variant.get("grip").isNull()) {
                assertThat(variant.get("sets").get(0).get("weightKg").asDouble()).isEqualTo(50.0);
            } else if ("MAG_CLOSE".equals(variant.get("grip").asText())) {
                assertThat(variant.get("sets").size()).isEqualTo(2);
            }
        }
        for (JsonNode lift : send(get("/api/analytics/lifts"), null, 200)) {
            if (pulldown.equals(lift.get("exerciseId").asText())) {
                assertThat(lift.get("grip").asText()).isEqualTo("MAG_CLOSE");
                assertThat(lift.get("trend").size()).isEqualTo(2);
            }
        }
        send(post("/api/workouts"), workout(today, "Bad grip", gripSet(pulldown, 55, 10, "ROPE")), 400);

        // --- one side at a time: its own chain; machine volume counts both sides, dumbbells are logged per hand already
        String legExtension = idByName(exercises, "Leg Extension");
        String curl = idByName(exercises, "Dumbbell Curl");
        send(post("/api/workouts"), workout(today.minusDays(6), "Both legs", set(legExtension, 60, 10)), 201);
        JsonNode oneSide = send(post("/api/workouts"), workout(today.minusDays(4), "One leg",
                sideSet(legExtension, 25, 10), sideSet(curl, 14, 10)), 201);
        assertThat(oneSide.get("totalVolumeKg").asDouble()).isEqualTo(25 * 10 * 2 + 14 * 10);
        assertThat(block(oneSide, legExtension).get("unilateral").asBoolean()).isTrue();
        assertThat(block(oneSide, legExtension).get("deltaDirection").asText()).isEqualTo("NEW");

        // --- 12s on every set, then more weight for 6 reps, is a new best; old rows are recoloured on start, sets stay as logged
        String crunch = idByName(exercises, "Ab Crunch Machine");
        send(post("/api/workouts"), workout(today.minusDays(5), "Abs 1", set(crunch, 50, 12), set(crunch, 50, 12)), 201);
        JsonNode movedUp = send(post("/api/workouts"), workout(today.minusDays(3), "Abs 2", set(crunch, 52.5, 6)), 201);
        assertThat(block(movedUp, crunch).get("deltaDirection").asText()).isEqualTo("UP");
        JsonNode topSets = send(get("/api/workouts/previous?exerciseIds=" + crunch), null, 200).get(0)
                .get("variants").get(0).get("topSets");
        assertThat(topSets.size()).isEqualTo(2);
        assertThat(topSets.get(0).get("weightKg").asDouble()).isEqualTo(50.0);
        assertThat(topSets.get(0).get("reps").asInt()).isEqualTo(12);
        jdbc.update("update exercise_history set rules_version = 1, delta_direction = 'DOWN' where exercise_id = ?::uuid", crunch);
        rejudge.run();
        assertThat(block(send(get("/api/workouts/" + movedUp.get("id").asText()), null, 200), crunch)
                .get("deltaDirection").asText()).isEqualTo("UP");
        assertThat(jdbc.queryForObject("select count(*) from exercise_history where exercise_id = ?::uuid", Integer.class, crunch)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from exercise_history where rules_version < 4", Integer.class)).isZero();

        // --- the Android app (origin https://localhost) passes CORS
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/sleep")
                        .header("Origin", "https://localhost").header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Access-Control-Allow-Origin", "https://localhost"));

        // --- watch sync: a personal key opens only POST /api/sync/health
        assertThat(send(get("/api/sync/status"), null, 200).get("hasKey").asBoolean()).isFalse();
        String syncKey = send(post("/api/sync/key"), null, 201).get("key").asText();
        assertThat(syncKey).startsWith("rck_");
        ZoneOffset ist = ZoneOffset.ofHoursMinutes(5, 30);
        String bed = today.minusDays(1).atTime(23, 30).atOffset(ist).toString();
        String deepStart = today.atTime(1, 30).atOffset(ist).toString();
        String deepEnd = today.atTime(3, 0).atOffset(ist).toString();
        String wake = today.atTime(7, 0).atOffset(ist).toString();
        Map<String, Object> watch = Map.of(
                "source", "APPLE_HEALTH",
                "steps", List.of(Map.of("date", today.toString(), "count", 8000)),
                "sleep", List.of(
                        Map.of("start", bed, "end", deepStart, "stage", "Core"),
                        Map.of("start", deepStart, "end", deepEnd, "stage", "Deep"),
                        Map.of("start", deepEnd, "end", wake, "stage", "REM"),
                        Map.of("start", bed, "end", wake, "stage", "Schlafen")));
        String synced = mvc.perform(post("/api/sync/health").header("X-Sync-Key", syncKey)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(watch)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode syncResult = json.readTree(synced);
        assertThat(syncResult.get("stepsDays").asInt()).isEqualTo(1);
        assertThat(syncResult.get("ignoredSamples").asInt()).isEqualTo(1);
        assertThat(syncResult.get("nights").get(0).get("date").asText()).isEqualTo(today.toString());
        assertThat(syncResult.get("nights").get(0).get("asleepMinutes").asInt()).isEqualTo(450);
        assertThat(syncResult.get("nights").get(0).get("band").asText()).isEqualTo("GOOD");
        // The key cannot read anything, and a wrong key gets nothing.
        mvc.perform(get("/api/sleep").header("X-Sync-Key", syncKey)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/sync/health").header("X-Sync-Key", "rck_wrong")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(watch)))
                .andExpect(status().isUnauthorized());
        // Sending the same day again replaces it: 6500 logged by hand + 9000 from the watch.
        Map<String, Object> resend = Map.of("source", "APPLE_HEALTH",
                "steps", List.of(Map.of("date", today.toString(), "count", 9000)));
        mvc.perform(post("/api/sync/health").header("X-Sync-Key", syncKey)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(resend)))
                .andExpect(status().isOk());
        assertThat(send(get("/api/cardio/steps"), null, 200).get("totalSteps").asInt()).isEqualTo(15500);
        JsonNode sleep = send(get("/api/sleep"), null, 200);
        assertThat(sleep.size()).isEqualTo(1);
        assertThat(sleep.get(0).get("deepMinutes").asInt()).isEqualTo(90);
        // The watch app's own score for a night replaces RepCheck's: Samsung said 74, so it shows 74 (Okay).
        Map<String, Object> withScore = Map.of("source", "APPLE_HEALTH",
                "sleep", watch.get("sleep"),
                "sleepScores", List.of(Map.of("date", today.toString(), "score", 74)));
        JsonNode scored = json.readTree(mvc.perform(post("/api/sync/health").header("X-Sync-Key", syncKey)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(withScore)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(scored.get("nights").get(0).get("score").asInt()).isEqualTo(74);
        assertThat(scored.get("nights").get(0).get("band").asText()).isEqualTo("OKAY");
        // A whole night from the watch app is stored exactly as sent, nothing recalculated.
        Map<String, Object> watchNight = new java.util.HashMap<>();
        watchNight.put("date", today.toString());
        watchNight.put("bedTime", "2026-12-19T19:13:00Z");
        watchNight.put("wakeTime", "2026-12-20T02:38:00Z");
        watchNight.put("asleepMinutes", 389);
        watchNight.put("awakeMinutes", 56);
        watchNight.put("lightMinutes", 252);
        watchNight.put("deepMinutes", 54);
        watchNight.put("remMinutes", 83);
        watchNight.put("score", 85);
        Map<String, Object> exact = Map.of("source", "APPLE_HEALTH", "sleep", watch.get("sleep"), "watchNights", List.of(watchNight));
        JsonNode stored = json.readTree(mvc.perform(post("/api/sync/health").header("X-Sync-Key", syncKey)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(exact)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode night0 = stored.get("nights").get(0);
        assertThat(stored.get("nights")).hasSize(1);
        assertThat(night0.get("score").asInt()).isEqualTo(85);
        assertThat(night0.get("asleepMinutes").asInt()).isEqualTo(389);
        assertThat(night0.get("deepMinutes").asInt()).isEqualTo(54);
        assertThat(night0.get("remMinutes").asInt()).isEqualTo(83);
        assertThat(night0.get("awakeMinutes").asInt()).isEqualTo(56);
        JsonNode syncStatus = send(get("/api/sync/status"), null, 200);
        assertThat(syncStatus.get("hasKey").asBoolean()).isTrue();
        assertThat(syncStatus.get("lastSource").asText()).isEqualTo("APPLE_HEALTH");
        send(post("/api/sync/health"), Map.of("source", "FITBIT"), 400);
        send(delete("/api/sync/key"), null, 204);
        mvc.perform(post("/api/sync/health").header("X-Sync-Key", syncKey)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(resend)))
                .andExpect(status().isUnauthorized());

        mvc.perform(auth(delete("/api/cardio/" + run.get("id").asText()))).andExpect(status().isNoContent());
        mvc.perform(auth(delete("/api/exercises/" + custom.get("id").asText()))).andExpect(status().isNoContent());
        send(delete("/api/exercises/" + bench), null, 404);

        // --- home: the same answers as one by one, and only the parts asked for
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("me", "/api/users/me");
        parts.put("templates", "/api/templates");
        parts.put("recent", "/api/workouts?page=0&size=60");
        parts.put("lifts", "/api/analytics/lifts");
        parts.put("streaks", "/api/streaks");
        parts.put("heatmap", "/api/analytics/heatmap?days=371");
        parts.put("sync", "/api/sync/status");
        parts.put("exercises", "/api/exercises");
        parts.put("steps", "/api/cardio/steps");
        parts.put("sleep", "/api/sleep?days=60");
        parts.put("previous", "/api/workouts/previous?exerciseIds=" + bench + "," + squat);
        JsonNode home = send(get("/api/home?parts=" + String.join(",", parts.keySet())
                + "&exerciseIds=" + bench + "," + squat), null, 200);
        assertThat(home.size()).isEqualTo(parts.size());
        for (Map.Entry<String, String> part : parts.entrySet()) {
            assertThat(home.get(part.getKey())).as(part.getKey()).isEqualTo(send(get(part.getValue()), null, 200));
        }
        assertThat(home.get("recent").get("items").get(0).get("setCount").asInt()).isPositive();
        assertThat(send(get("/api/home?parts=me,lifts"), null, 200).size()).isEqualTo(2);
        mvc.perform(get("/api/home?parts=me")).andExpect(status().isUnauthorized());

        // --- demo: anyone can say they opened it; the name shows up for the admin
        mvc.perform(post("/api/demo/visits").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "  Priya  ")))).andExpect(status().isNoContent());
        mvc.perform(post("/api/demo/visits").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "")))).andExpect(status().isBadRequest());

        // --- admin: a user token can't open it; the admin login can
        send(get("/api/admin/stats"), null, 401);
        mvc.perform(post("/api/admin/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", "boss", "password", "nope"))))
                .andExpect(status().isUnauthorized());
        String adminLogin = mvc.perform(post("/api/admin/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", "boss", "password", "admin-pass-123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String adminToken = json.readTree(adminLogin).get("token").asText();
        mvc.perform(get("/api/exercises").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());
        JsonNode stats = json.readTree(mvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(stats.get("totalUsers").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(stats.get("newToday").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(stats.get("signupsLast30Days").size()).isEqualTo(30);
        assertThat(stats.get("recentUsers").get(0).has("email")).isTrue();
        assertThat(stats.get("demoVisits").asLong()).isEqualTo(1);
        assertThat(stats.get("recentDemoVisits").get(0).get("name").asText()).isEqualTo("Priya");
        send(get("/api/admin/load"), null, 401);
        JsonNode load = json.readTree(mvc.perform(get("/api/admin/load").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(load.get("cpuMs").asLong()).isPositive();
        assertThat(load.get("databaseMs").asDouble()).isPositive();
    }

    // ------------------------------------------------------------- helpers

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int expectedStatus) throws Exception {
        MockHttpServletRequestBuilder prepared = auth(request);
        if (body != null) {
            prepared = prepared.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        String response = mvc.perform(prepared)
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return response.isBlank() ? json.nullNode() : json.readTree(response);
    }

    private static Map<String, Object> set(String exerciseId, double weightKg, int reps) {
        return Map.of("exerciseId", exerciseId, "weightKg", weightKg, "reps", reps);
    }

    private static Map<String, Object> formSet(String exerciseId, double weightKg, int reps, int cleanReps) {
        return Map.of("exerciseId", exerciseId, "weightKg", weightKg, "reps", reps, "cleanReps", cleanReps);
    }

    private static Map<String, Object> holdSet(String exerciseId, double weightKg, int reps, int holdSeconds) {
        return Map.of("exerciseId", exerciseId, "weightKg", weightKg, "reps", reps, "holdSeconds", holdSeconds);
    }

    private static Map<String, Object> gripSet(String exerciseId, double weightKg, int reps, String grip) {
        return Map.of("exerciseId", exerciseId, "weightKg", weightKg, "reps", reps, "grip", grip);
    }

    private static Map<String, Object> sideSet(String exerciseId, double weightKg, int reps) {
        return Map.of("exerciseId", exerciseId, "weightKg", weightKg, "reps", reps, "unilateral", true);
    }

    private static JsonNode gripBlock(JsonNode workout, String grip) {
        for (JsonNode block : workout.get("exercises")) {
            if (grip.equals(block.get("grip").asText())) {
                return block;
            }
        }
        throw new AssertionError("Grip " + grip + " not in workout");
    }

    @SafeVarargs
    private static Map<String, Object> workout(LocalDate date, String name, Map<String, Object>... sets) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("sessionDate", date.toString());
        body.put("sets", new ArrayList<>(List.of(sets)));
        return body;
    }

    private static String idByName(JsonNode exercises, String name) {
        for (JsonNode exercise : exercises) {
            if (name.equals(exercise.get("name").asText())) {
                return exercise.get("id").asText();
            }
        }
        throw new AssertionError("No exercise named " + name);
    }

    private static JsonNode block(JsonNode workout, String exerciseId) {
        for (JsonNode block : workout.get("exercises")) {
            if (exerciseId.equals(block.get("exerciseId").asText())) {
                return block;
            }
        }
        throw new AssertionError("Exercise " + exerciseId + " not in workout");
    }

    private static JsonNode muscle(JsonNode volume, String muscleGroup) {
        for (JsonNode muscle : volume.get("muscles")) {
            if (muscleGroup.equals(muscle.get("muscleGroup").asText())) {
                return muscle;
            }
        }
        throw new AssertionError("No muscle " + muscleGroup);
    }
}
