package com.resumeanalyser.backend.dto.candidate;

import jakarta.validation.constraints.NotBlank;

public record CreateApplicationRequest(
        @NotBlank String jobId,
        @NotBlank String cvId
) {}
