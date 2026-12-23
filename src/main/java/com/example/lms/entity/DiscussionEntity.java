package com.example.lms.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.util.*;

@Entity @Table(name = "discussions") @Getter @Setter
public class DiscussionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long companyId;
    @Column(nullable = false) private Long createdBy;
    @Column(nullable = false, length = 100) private String subject;
    @Column(nullable = false, length = 2000) private String description;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "discussion_audiences", joinColumns = @JoinColumn(name = "discussion_id"))
    @Column(name = "audience", length = 20)
    private Set<String> audiences = new HashSet<>();
    private Instant createdAt = Instant.now();
}
