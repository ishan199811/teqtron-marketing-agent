package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.DoNotContactEntry;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DoNotContactRepository extends JpaRepository<DoNotContactEntry, Long> {
    boolean existsByDomainIgnoreCase(String domain);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByCompanyNameIgnoreCase(String companyName);
    List<DoNotContactEntry> findAllByOrderByCreatedAtDesc();
}
