package com.example.lms.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

public final class AssignmentDto {
    private AssignmentDto() {}

    public record CreateRequest(@NotBlank @Size(max = 200) String title, @NotNull @Future Instant dueAt,
                                @NotEmpty List<@NotBlank @Size(max = 5000) String> questions) {}

    public record SubmitRequest(@NotNull Map<Integer, String> answers) {}

    public record ReviewRequest(@NotNull @Min(0) @Max(100) Integer score, @NotNull Boolean passed,
                                @Size(max = 5000) String feedback) {}

    public record Summary(Long id, String title, Instant dueAt) {}

    public record Submission(Long id, Long userId, int attemptNo, String status, long timeSpentSeconds,
                             Instant submittedAt, Integer score, Boolean passed, String feedback,
                             Map<Integer, String> answers, Map<Integer, String> files) {}

    public record View(Long id, String title, Instant dueAt, boolean open, int maxAttempts,
                       List<String> questions, Submission submission) {}
}
