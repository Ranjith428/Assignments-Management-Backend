package com.example.lms.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

public final class DiscussionDto {
    private DiscussionDto() {}

    public record Request(
            @NotBlank(message = "Enter a Subject")
            @Size(min = 3, max = 100, message = "Subject must be 3 to 100 characters") String subject,
            @NotBlank(message = "Enter a description")
            @Size(min = 10, max = 2000, message = "Description must be 10 to 2000 characters") String description,
            @NotEmpty(message = "Select at least one user group who can view this discussion")
            Set<@Pattern(regexp = "LEARNER|INSTRUCTOR|ADMIN") String> audiences) {}

    public record MessageRequest(
            @NotBlank(message = "Enter a message")
            @Size(max = 2000, message = "Message is too long") String body) {}

    public record Item(Long id, String subject, String description, Set<String> audiences, long replies) {}

    public record Message(Long id, String authorName, String body, Instant createdAt) {}

    public record ListResponse(boolean canManage, List<Item> items) {}
}
