package com.repcheck.api.job;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class KeepAwakeTest {

    @Test
    void pingsTheHealthEndpointOfTheExternalUrl() {
        assertThat(new KeepAwake("https://repcheck-api.onrender.com/").url())
                .isEqualTo("https://repcheck-api.onrender.com/api/health");
    }

    @Test
    void doesNothingWithoutAnExternalUrl() {
        assertThat(new KeepAwake("").url()).isNull();
        new KeepAwake("").ping();
    }
}
