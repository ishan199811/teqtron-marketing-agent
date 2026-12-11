package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.WeeklyProposal;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeeklyProposalRepository extends JpaRepository<WeeklyProposal, Long> {
    List<WeeklyProposal> findAllByOrderByCreatedAtDesc();
}
