package com.technova;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlertRuleRepo extends JpaRepository<AlertRule, Long> {
    List<AlertRule> findByActiveTrue();

    List<AlertRule> findByTriggeredAtIsNotNullAndNotifiedFalse();

    List<AlertRule> findAllByOrderByCreatedAtDesc();
}
