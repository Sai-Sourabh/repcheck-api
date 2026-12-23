package com.repcheck.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.repcheck.api.dto.HomeDtos.HomeResponse;
import com.repcheck.api.exception.ApiException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

class HomeServiceTest {

    private final UUID user = UUID.randomUUID();
    private final UserService users = mock(UserService.class);
    private final TemplateService templates = mock(TemplateService.class);
    private final AnalyticsService analytics = mock(AnalyticsService.class);
    private final StreakService streaks = mock(StreakService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private HomeService home;

    private HomeService home(int connections) {
        home = new HomeService(users, templates, mock(WorkoutService.class), analytics, streaks,
                mock(CardioService.class), mock(HealthSyncService.class), mock(ExerciseService.class),
                transactions, connections);
        return home;
    }

    @AfterEach
    void close() {
        home.close();
    }

    @Test
    void lanesRunSideBySide() {
        CountDownLatch both = new CountDownLatch(2);
        when(templates.list(user)).thenAnswer(call -> meet(both));
        when(analytics.lifts(user)).thenAnswer(call -> meet(both));

        HomeResponse answer = home(8).get(user, Set.of("templates", "lifts"), null);

        assertThat(answer.templates()).isEmpty();
        assertThat(answer.lifts()).isEmpty();
        assertThat(answer.me()).isNull();
    }

    private static List<?> meet(CountDownLatch both) throws InterruptedException {
        both.countDown();
        assertThat(both.await(5, TimeUnit.SECONDS)).as("the other lane started too").isTrue();
        return List.of();
    }

    @Test
    void lanesNobodyAskedForTakeNoConnection() {
        home(8).get(user, Set.of("me"), null);

        verify(transactions, times(1)).getTransaction(any());
        verifyNoInteractions(streaks);
    }

    @Test
    void worksWithASingleConnection() {
        assertThat(home(1).get(user, Set.of("templates", "lifts", "streaks", "me"), null).templates()).isEmpty();
    }

    @Test
    void aLanesOwnErrorComesThrough() {
        when(users.me(user)).thenThrow(ApiException.unauthorized("Account no longer exists"));

        assertThatThrownBy(() -> home(8).get(user, Set.of("me", "templates"), null))
                .isInstanceOf(ApiException.class).hasMessage("Account no longer exists");
    }
}
