package com.technova;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface HeadlineRepo extends JpaRepository<Headline, Long> {
    boolean existsByLink(String link);

    List<Headline> findAllByOrderByPublishedAtDesc(Pageable page);

    @Transactional
    long deleteByFetchedAtBefore(Instant t);
}
