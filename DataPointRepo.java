package com.technova;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DataPointRepo extends JpaRepository<DataPoint, Long> {
    Optional<DataPoint> findFirstByMetricOrderByTsDesc(String metric);

    Optional<DataPoint> findFirstByMetricAndTsBeforeOrderByTsDesc(String metric, Instant ts);

    List<DataPoint> findByMetricAndTsAfterOrderByTsAsc(String metric, Instant ts);

    @Query("select distinct d.metric from DataPoint d order by d.metric")
    List<String> metrics();

    @Transactional
    long deleteByTsBefore(Instant ts);
}
