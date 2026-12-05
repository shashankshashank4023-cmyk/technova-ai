package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "alert_rule")
public class AlertRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(nullable = false, length = 64) public String metric;
    @Column(nullable = false, length = 8) public String op;
    @Column(nullable = false) public double threshold;
    @Column(nullable = false) public boolean active = true;
    @Column(nullable = false) public boolean notified = false;
    @Column(nullable = false) public Instant createdAt = Instant.now();
    public Instant triggeredAt;
    public Double triggeredValue;
}
