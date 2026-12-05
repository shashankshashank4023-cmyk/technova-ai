package com.technova;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ChatLogRepo extends JpaRepository<ChatLog, Long> {
    long countByMode(String mode);

    @Query("select avg(c.latencyMs) from ChatLog c")
    Double averageLatency();
}
