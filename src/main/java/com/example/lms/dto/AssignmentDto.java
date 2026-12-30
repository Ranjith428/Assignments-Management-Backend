package com.example.lms.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

public final class AssignmentDto {
    private AssignmentDto() {}

    private static final String POINTS = "Points must be a whole number between 1 and 100.";

    public record QuestionRequest(
            @Size(max = 2000, message = "Question text cannot exceed 2000 characters.") String text,
            String questionFileId,
            @Size(max = 5000, message = "Answer cannot exceed 5000 characters") String modelAnswer,
            String answerFileId) {}

    public record SaveRequest(
            @Size(max = 100) String requestKey,
            Long sectionId,
            Integer revision,
            boolean textReply,
            boolean fileReply,
            @DecimalMin(value = "1", message = POINTS) @DecimalMax(value = "100", message = POINTS)
            @Digits(integer = 3, fraction = 0, message = POINTS) BigDecimal points,
            Instant dueAt,
            @NotEmpty(message = "Add at least one question.") List<@NotNull @Valid QuestionRequest> questions) {}

    public record FileRef(String id, String name, long size, boolean available) {}

    public record QuestionDetail(String text, FileRef questionFile, String modelAnswer, FileRef answerFile) {}

    /** Manager view of one assignment. attemptCount > 0 means its questions are locked. */
    public record Detail(Long id, String title, int revision, boolean textReply, boolean fileReply, Integer points,
                         Instant dueAt, int attemptCount, List<QuestionDetail> questions) {}

    public record SubmitRequest(@NotNull Map<Integer, String> answers) {}

    /** The upper limit depends on the assignment's points, so the service checks it. */
    public record ReviewRequest(@NotNull @Min(0) Integer score, @NotNull Boolean passed,
                                @Size(max = 5000) String feedback) {}

    public record Summary(Long id, String title, Instant dueAt, Long sectionId) {}

    public record Submission(Long id, Long userId, String learnerName, int attemptNo, String status,
                             long timeSpentSeconds, Instant submittedAt, Integer score, Boolean passed,
                             String feedback, Map<Integer, String> answers, Map<Integer, String> files) {}

    /** Learner view: no model answers. */
    public record View(Long id, String title, Instant dueAt, boolean open, int maxAttempts,
                       boolean textReply, boolean fileReply, int maxScore, List<String> questions,
                       Map<Integer, String> questionFiles, Submission submission) {}
}
