package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/** One reading of a live metric (an exchange rate, a price, a temperature) at a point in time. */
@Entity
@Table(name = "data_point", indexes = @Index(name = "idx_dp_metric_ts", columnList = "metric, ts"))
public class DataPoint {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(nullable = false, length = 64) public String metric;
    @Column(nullable = false, length = 120) public String label;
    @Column(nullable = false, length = 16) public String unit;
    @Column(nullable = false) public double val;
    @Column(nullable = false) public Instant ts;

    public DataPoint() {}

    public DataPoint(String metric, String label, String unit, double val, Instant ts) {
        this.metric = metric; this.label = label; this.unit = unit; this.val = val; this.ts = ts;
    }
}
