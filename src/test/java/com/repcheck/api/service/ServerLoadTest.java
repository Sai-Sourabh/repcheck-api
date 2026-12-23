package com.repcheck.api.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ServerLoadTest {

    @Test
    void readsTheShareOfACoreAndTheTimeSpentWaitingForIt() {
        assertThat(ServerLoadService.cpuLimit(List.of("10000 100000"))).isEqualTo(0.1);
        assertThat(ServerLoadService.cpuLimit(List.of("max 100000"))).isNull();
        assertThat(ServerLoadService.cpuLimit(List.of())).isNull();
        assertThat(ServerLoadService.throttledMs(List.of("usage_usec 5", "nr_throttled 3", "throttled_usec 42000"))).isEqualTo(42L);
        assertThat(ServerLoadService.throttledMs(List.of())).isNull();
    }
}
