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
    @Column(nullable = false) private Instant dueAt;
    @ElementCollection @CollectionTable(name = "assignment_questions") @OrderColumn
    @Column(length = 5000, nullable = false)
    private List<String> questions = new ArrayList<>();
}
