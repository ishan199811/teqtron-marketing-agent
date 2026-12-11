package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.KnowledgeItem;
import com.salesswift.marketing.entity.KnowledgeType;
import com.salesswift.marketing.entity.OfferLine;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeItemRepository extends JpaRepository<KnowledgeItem, Long> {
    List<KnowledgeItem> findByActiveTrueOrderByOfferLineAscTypeAsc();
    List<KnowledgeItem> findByActiveTrueAndOfferLineOrActiveTrueAndOfferLineIsNull(OfferLine offerLine);
    List<KnowledgeItem> findByActiveTrueAndType(KnowledgeType type);
}
