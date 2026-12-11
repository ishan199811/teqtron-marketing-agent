package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.DailyRunLog;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DailyRunLogRepository extends JpaRepository<DailyRunLog, Long> {
    Optional<DailyRunLog> findFirstByRunTypeOrderByStartedAtDesc(String runType);
    List<DailyRunLog> findTop20ByOrderByStartedAtDesc();
}
