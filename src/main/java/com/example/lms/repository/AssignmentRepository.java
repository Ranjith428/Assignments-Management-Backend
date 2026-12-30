package com.example.lms.repository;

import com.example.lms.entity.AssignmentEntity;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface AssignmentRepository extends JpaRepository<AssignmentEntity, Long> {
    List<AssignmentEntity> findByCourseIdOrderByDueAt(Long courseId);
    Optional<AssignmentEntity> findFirstByCourseIdAndRequestKey(Long courseId, String requestKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AssignmentEntity a where a.id = ?1")
    Optional<AssignmentEntity> lockById(Long id);
}
