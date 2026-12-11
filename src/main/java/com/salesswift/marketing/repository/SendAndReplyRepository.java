package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.SendAndReply;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SendAndReplyRepository extends JpaRepository<SendAndReply, Long> {
    long countBySendingInboxEmailIgnoreCaseAndSentAtAfter(String sendingInboxEmail, LocalDateTime since);
    List<SendAndReply> findAllByOrderBySentAtDesc();
    List<SendAndReply> findByAccountIdOrderBySentAtDesc(Long accountId);
    List<SendAndReply> findByContactId(Long contactId);
    Optional<SendAndReply> findByGmailThreadId(String gmailThreadId);
    Optional<SendAndReply> findFirstByDraftIdOrderBySentAtDesc(Long draftId);
}
