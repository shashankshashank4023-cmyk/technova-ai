package com.technova;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface StoredAnswerRepo extends JpaRepository<StoredAnswer, Long> {
    Optional<StoredAnswer> findFirstByTopicAndQuestionAndCreatedMsGreaterThanOrderByCreatedMsDesc(String topic, String question, long minCreatedMs);

    List<StoredAnswer> findAllByOrderByCreatedMsDesc(Pageable page);

    @Transactional
    long deleteByCreatedMsLessThan(long ms);
}
