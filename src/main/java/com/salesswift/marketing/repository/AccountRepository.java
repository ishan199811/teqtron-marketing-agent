package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.Account;
import com.salesswift.marketing.entity.AccountStatus;
import com.salesswift.marketing.entity.OfferLine;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long> {
    Optional<Account> findByDomainIgnoreCase(String domain);
    Optional<Account> findByCompanyNameIgnoreCase(String companyName);
    List<Account> findAllByOrderByIcpScoreDescUpdatedAtDesc();
    List<Account> findByOfferLineOrderByIcpScoreDesc(OfferLine offerLine);
    List<Account> findByStatusOrderByIcpScoreDesc(AccountStatus status);
}
