package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.ApiCostLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiCostLogRepository extends JpaRepository<ApiCostLog, Long> {
    List<ApiCostLog> findAllByOrderByLoggedAtDesc();
}
