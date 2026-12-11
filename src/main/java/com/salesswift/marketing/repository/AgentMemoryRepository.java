package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.AgentMemoryNote;
import com.salesswift.marketing.entity.OfferLine;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentMemoryRepository extends JpaRepository<AgentMemoryNote, Long> {
    List<AgentMemoryNote> findTop30ByActiveTrueOrderByCreatedAtDesc();
    List<AgentMemoryNote> findByActiveTrueAndOfferLineOrActiveTrueAndOfferLineIsNullOrderByCreatedAtDesc(OfferLine offerLine);
}
