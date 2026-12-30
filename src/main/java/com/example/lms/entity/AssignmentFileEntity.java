package com.example.lms.entity;

import jakarta.persistence.*;
import lombok.*;

/** A file uploaded by an Admin / Instructor. The id is also its name on disk. */
@Entity @Table(name = "assignment_uploads") @Getter @Setter
public class AssignmentFileEntity {
    @Id @Column(length = 36) private String id;
    @Column(nullable = false) private Long courseId;
    /** null until the assignment is saved. */
    private Long assignmentId;
    @Column(nullable = false) private String fileName;
    @Column(nullable = false) private long size;
}
