package com.technova;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackRepo extends JpaRepository<Feedback, Long> {
    long countByRating(int rating);

    long countByLiveAndRating(boolean live, int rating);

    long countByLive(boolean live);
}
