package com.example.lms.repository;

import com.example.lms.entity.AssignmentEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssignmentRepository extends JpaRepository<AssignmentEntity, Long> {
    List<AssignmentEntity> findByCourseIdOrderByDueAt(Long courseId);
}
