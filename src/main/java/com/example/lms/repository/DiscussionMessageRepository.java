package com.example.lms.repository;

import com.example.lms.entity.DiscussionMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DiscussionMessageRepository extends JpaRepository<DiscussionMessageEntity, Long> {
    List<DiscussionMessageEntity> findByDiscussionIdOrderByIdAsc(Long discussionId);
    long countByDiscussionId(Long discussionId);
    void deleteByDiscussionId(Long discussionId);
}
