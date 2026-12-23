package com.example.lms.repository;

import com.example.lms.entity.DiscussionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DiscussionRepository extends JpaRepository<DiscussionEntity, Long> {
    List<DiscussionEntity> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
}
