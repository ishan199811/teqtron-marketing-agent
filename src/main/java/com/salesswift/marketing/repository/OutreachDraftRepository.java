package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.DraftChannel;
import com.salesswift.marketing.entity.DraftStatus;
import com.salesswift.marketing.entity.OutreachDraft;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutreachDraftRepository extends JpaRepository<OutreachDraft, Long> {
    List<OutreachDraft> findByStatusOrderByCreatedAtDesc(DraftStatus status);
    List<OutreachDraft> findByStatusAndChannelInOrderByCreatedAtDesc(DraftStatus status, Collection<DraftChannel> channels);
    List<OutreachDraft> findByChannelOrderByCreatedAtDesc(DraftChannel channel);
    List<OutreachDraft> findBySequenceGroupIdOrderByChannelAsc(String sequenceGroupId);
    List<OutreachDraft> findByAccountIdOrderByCreatedAtDesc(Long accountId);
    List<OutreachDraft> findByContactIdAndStatusIn(Long contactId, Collection<DraftStatus> statuses);
    List<OutreachDraft> findByStatusAndScheduledForDateLessThanEqual(DraftStatus status, LocalDate date);
    long countByStatusAndSentAtAfter(DraftStatus status, LocalDateTime startOfDay);
    long countByStatusAndChannelIn(DraftStatus status, Collection<DraftChannel> channels);
    long countByStatusAndApprovedAtAfter(DraftStatus status, LocalDateTime since);
}
