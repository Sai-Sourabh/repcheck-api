package com.repcheck.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class DemoDtos {

    private DemoDtos() {
    }

    /** Sent when someone opens the demo: the name they typed. */
    public record DemoVisitRequest(@NotBlank @Size(max = 40) String name) {
    }
}
