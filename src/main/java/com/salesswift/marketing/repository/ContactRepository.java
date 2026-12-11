package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.Contact;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContactRepository extends JpaRepository<Contact, Long> {
    Optional<Contact> findByEmailIgnoreCase(String email);
    Optional<Contact> findByUnsubscribeToken(String unsubscribeToken);
    List<Contact> findByAccountId(Long accountId);
}
