package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.OfferLine;
import com.salesswift.marketing.entity.OfferLineIcp;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OfferLineIcpRepository extends JpaRepository<OfferLineIcp, Long> {
    Optional<OfferLineIcp> findByOfferLine(OfferLine offerLine);
    List<OfferLineIcp> findByPilotEnabledTrue();
}
