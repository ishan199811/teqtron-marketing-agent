package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.SendingInbox;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SendingInboxRepository extends JpaRepository<SendingInbox, Long> {
    List<SendingInbox> findByActiveTrueOrderByIdAsc();
    Optional<SendingInbox> findByEmailAddressIgnoreCase(String emailAddress);
}
