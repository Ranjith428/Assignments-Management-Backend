package com.example.lms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import lombok.*;

@Entity @Table(name = "assignments") @Getter @Setter
public class AssignmentEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long courseId;
    @Column(nullable = false) private String title;
    /** Organize Modules section it was added to. null on older rows. */
    private Long sectionId;
    /** Optional. null = no deadline. */
    private Instant dueAt;
    /** Max points of EACH question. Optional. */
    private Integer points;
    /** Reply methods. null on rows created before these columns existed. */
    private Boolean textReply;
    private Boolean fileReply;
    /** Bumped on every update, to detect two people editing at once. */
    private Integer revision;
    /** Sent by the browser, so a retried "create" never makes a duplicate. */
    private String requestKey;

    @ElementCollection @CollectionTable(name = "assignment_questions") @OrderColumn
    private List<Question> questions = new ArrayList<>();

    @Embeddable @Getter @Setter @NoArgsConstructor @AllArgsConstructor
    public static class Question {
        /** Keeps the old column name, so existing questions stay as they are. "" when the question is a file only. */
        @Column(name = "questions", length = 5000, nullable = false) private String text;
        private String questionFileId;
        /** Instructor's reference answer. Never sent to learners. */
        @Column(length = 5000) private String modelAnswer;
        private String answerFileId;
    }
}
