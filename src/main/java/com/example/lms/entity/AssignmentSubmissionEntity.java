package com.example.lms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import lombok.*;

@Entity @Getter @Setter
@Table(name = "assignment_submissions",
       uniqueConstraints = @UniqueConstraint(columnNames = {"assignment_id", "user_id", "attempt_no"}))
public class AssignmentSubmissionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "assignment_id", nullable = false) private Long assignmentId;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "attempt_no", nullable = false) private int attemptNo;
    @Column(nullable = false) private String status; // IN_PROGRESS, SUBMITTED, REVIEWED
    private Instant startedAt;
    private Instant submittedAt;
    private Integer score;
    private Boolean passed;
    @Column(length = 5000) private String feedback;
    @ElementCollection @CollectionTable(name = "assignment_answers") @MapKeyColumn(name = "question_no")
    private Map<Integer, Answer> answers = new HashMap<>();

    @Embeddable @Getter @Setter
    public static class Answer {
        @Column(length = 5000) private String answerText;
        private String fileName;
        private String storedName;
    }
}
