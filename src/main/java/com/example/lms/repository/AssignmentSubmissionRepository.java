package com.example.lms.repository;

import com.example.lms.entity.AssignmentSubmissionEntity;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface AssignmentSubmissionRepository extends JpaRepository<AssignmentSubmissionEntity, Long> {
    Optional<AssignmentSubmissionEntity> findFirstByAssignmentIdAndUserIdOrderByAttemptNoDesc(Long assignmentId, Long userId);
    List<AssignmentSubmissionEntity> findByAssignmentId(Long assignmentId);

    /** Row lock so two tabs or double clicks cannot submit the same attempt twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AssignmentSubmissionEntity s where s.id = ?1")
    Optional<AssignmentSubmissionEntity> lockById(Long id);
}
