package com.example.lms.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity @Table(name = "discussion_messages") @Getter @Setter
public class DiscussionMessageEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long discussionId;
    @Column(nullable = false) private String authorName;
    @Column(nullable = false, length = 2000) private String body;
    private Instant createdAt = Instant.now();
}
