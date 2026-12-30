package com.example.lms.repository;

import com.example.lms.entity.AssignmentFileEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssignmentFileRepository extends JpaRepository<AssignmentFileEntity, String> {
    List<AssignmentFileEntity> findByAssignmentId(Long assignmentId);
}
