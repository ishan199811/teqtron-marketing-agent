package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.AccountBrief;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountBriefRepository extends JpaRepository<AccountBrief, Long> {
    Optional<AccountBrief> findFirstByAccountIdOrderByCreatedAtDesc(Long accountId);
    List<AccountBrief> findByAccountIdOrderByCreatedAtDesc(Long accountId);
}
