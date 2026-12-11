package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.DecisionLog;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DecisionLogRepository extends JpaRepository<DecisionLog, Long> {
    List<DecisionLog> findAllByOrderByDecidedAtDesc();
    List<DecisionLog> findByDecidedAtAfterOrderByDecidedAtDesc(LocalDateTime since);
    List<DecisionLog> findByDraftIdOrderByDecidedAtDesc(Long draftId);
    List<DecisionLog> findByAccountIdOrderByDecidedAtDesc(Long accountId);
}
