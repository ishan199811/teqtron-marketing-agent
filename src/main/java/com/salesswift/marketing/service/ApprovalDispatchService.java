package com.salesswift.marketing.service;

import com.salesswift.marketing.dto.ApprovalRequest;
import com.salesswift.marketing.dto.EngagementEventRequest;
import com.salesswift.marketing.dto.RejectRequest;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Owns the Stage 6 Human Approval Gate and Backend-Only Dispatch:
 * - Nothing leaves Teqtron without explicit approval by a named authenticated reviewer.
 * - Tracks version, light vs. heavy edit severity, reviewer time, and structured rejection reasons.
 * - Feeds rejection lessons into Claude's Memory (AgentMemoryRepository).
 * - Syncs every decision, send, reply, bounce, opt-out, and meeting to HubSpot.
 */
@Service
public class ApprovalDispatchService {

    private final OutreachDraftRepository draftRepo;
    private final DecisionLogRepository decisionRepo;
    private final SendAndReplyRepository sendRepo;
    private final ContactRepository contactRepo;
    private final AccountRepository accountRepo;
    private final AgentMemoryRepository memoryRepo;
    private final ComplianceService complianceService;
    private final GmailSenderService gmailSenderService;
    private final HubSpotSyncService hubSpotSyncService;

    @Value("${teqtron.pilot.followup-touch2-days:4}")
    private int touch2Days;

    @Value("${teqtron.pilot.followup-touch3-days:8}")
    private int touch3Days;

    public ApprovalDispatchService(
            OutreachDraftRepository draftRepo,
            DecisionLogRepository decisionRepo,
            SendAndReplyRepository sendRepo,
            ContactRepository contactRepo,
            AccountRepository accountRepo,
            AgentMemoryRepository memoryRepo,
            ComplianceService complianceService,
            GmailSenderService gmailSenderService,
            HubSpotSyncService hubSpotSyncService) {
        this.draftRepo = draftRepo;
        this.decisionRepo = decisionRepo;
        this.sendRepo = sendRepo;
        this.contactRepo = contactRepo;
        this.accountRepo = accountRepo;
        this.memoryRepo = memoryRepo;
        this.complianceService = complianceService;
        this.gmailSenderService = gmailSenderService;
        this.hubSpotSyncService = hubSpotSyncService;
    }

    public OutreachDraft editDraft(Long draftId, String newSubject, String newBody) {
        OutreachDraft draft = draftRepo.findById(draftId)
                .orElseThrow(() -> new IllegalArgumentException("Draft not found: " + draftId));
        if (draft.getChannel() == DraftChannel.LINKEDIN_NOTE && newBody != null && newBody.length() > 300) {
            throw new IllegalArgumentException("LinkedIn connection note must be strictly under 300 characters.");
        }
        if (newSubject != null) draft.setSubject(newSubject);
        if (newBody != null) draft.setBody(newBody);
        draft.setVersion(draft.getVersion() + 1);
        return draftRepo.save(draft);
    }

    public OutreachDraft approveDraft(Long draftId, ApprovalRequest req, String authenticatedReviewer) {
        OutreachDraft draft = draftRepo.findById(draftId)
                .orElseThrow(() -> new IllegalArgumentException("Draft not found: " + draftId));

        if (req != null) {
            if (req.subject() != null && !req.subject().equals(draft.getSubject())) {
                draft.setSubject(req.subject());
                draft.setVersion(draft.getVersion() + 1);
            }
            if (req.body() != null && !req.body().equals(draft.getBody())) {
                if (draft.getChannel() == DraftChannel.LINKEDIN_NOTE && req.body().length() > 300) {
                    throw new IllegalArgumentException("LinkedIn connection note must be strictly under 300 characters.");
                }
                draft.setBody(req.body());
                draft.setVersion(draft.getVersion() + 1);
            }
        }

        double changeRatio = calculateChangeRatio(
                safe(draft.getOriginalSubject()) + "\n" + safe(draft.getOriginalBody()),
                safe(draft.getSubject()) + "\n" + safe(draft.getBody()));
        EditSeverity severity = classifyEditSeverity(changeRatio);

        draft.setApprovedBy(authenticatedReviewer);
        draft.setApprovedAt(LocalDateTime.now());
        draft.setStatus(DraftStatus.APPROVED);
        draft = draftRepo.save(draft);

        DecisionLog decision = new DecisionLog();
        decision.setDraftId(draft.getId());
        decision.setAccountId(draft.getAccount() != null ? draft.getAccount().getId() : null);
        decision.setOfferLine(draft.getOfferLine());
        decision.setAction(severity == EditSeverity.NONE ? "APPROVED" : "EDITED_AND_APPROVED");
        decision.setEditSeverity(severity);
        decision.setEditChangeRatio(changeRatio);
        decision.setReviewerName(authenticatedReviewer);
        decision.setReviewDurationSeconds(req != null ? req.reviewDurationSeconds() : null);
        decision.setSyncedToHubspot(hubSpotSyncService.logDecisionNote(draft, decision));
        decisionRepo.save(decision);

        boolean shouldSendNow = req != null && Boolean.TRUE.equals(req.sendImmediately())
                && isEmailChannel(draft.getChannel())
                && !complianceService.isDryRunMode();
        if (shouldSendNow) {
            return sendApprovedDraft(draft.getId());
        }
        return draft;
    }

    public OutreachDraft sendApprovedDraft(Long draftId) {
        OutreachDraft draft = draftRepo.findById(draftId)
                .orElseThrow(() -> new IllegalArgumentException("Draft not found: " + draftId));

        // NON-NEGOTIABLE RULE 1: Zero messages sent without human approval
        if (draft.getStatus() != DraftStatus.APPROVED || draft.getApprovedBy() == null || draft.getApprovedBy().isBlank()) {
            throw new IllegalStateException("Blocked: Human approval by a named reviewer is required before sending.");
        }

        // LinkedIn notes and posts are NEVER sent automatically by backend (Section 4 & 5)
        if (!isEmailChannel(draft.getChannel())) {
            throw new IllegalStateException("Blocked: LinkedIn notes and posts must be sent/published manually by a person.");
        }

        // Dry-run kill switch (Pilot Step 4: 20 accounts with sending switched off)
        if (complianceService.isDryRunMode()) {
            throw new IllegalStateException("Blocked: Pilot DRY-RUN mode is enabled. Disable dry-run mode to send live emails.");
        }

        Contact contact = draft.getContact();
        var compliance = complianceService.checkBeforeSending(contact);
        if (!compliance.allowed()) {
            throw new IllegalStateException("Blocked by compliance (" + compliance.blockCategory() + "): " + compliance.reason());
        }

        GmailSenderService.SendResult result = gmailSenderService.sendCompliantEmail(
                contact, draft.getSubject(), draft.getBody());

        draft.setStatus(DraftStatus.SENT);
        draft.setSentAt(LocalDateTime.now());
        draft = draftRepo.save(draft);

        SendAndReply sendRecord = new SendAndReply();
        sendRecord.setDraftId(draft.getId());
        sendRecord.setContactId(contact.getId());
        sendRecord.setAccountId(draft.getAccount() != null ? draft.getAccount().getId() : null);
        sendRecord.setOfferLine(draft.getOfferLine());
        sendRecord.setRecipientEmail(contact.getEmail());
        sendRecord.setSendingInboxEmail(result.sendingInboxEmail());
        sendRecord.setGmailMessageId(result.gmailMessageId());
        sendRecord.setGmailThreadId(result.gmailThreadId());
        sendRecord.setSentAt(LocalDateTime.now());
        sendRecord.setHubspotEngagementId(hubSpotSyncService.logSendOrReplyNote(sendRecord, "EMAIL_SENT"));
        sendRepo.save(sendRecord);

        if (draft.getAccount() != null) {
            Account acc = draft.getAccount();
            acc.setStatus(AccountStatus.CONTACTED);
            accountRepo.save(acc);
            hubSpotSyncService.upsertCompany(acc);
        }

        // Anchor follow-up scheduled dates to actual Touch 1 send date
        if (draft.getChannel() == DraftChannel.EMAIL_TOUCH_1 && draft.getSequenceGroupId() != null) {
            List<OutreachDraft> seq = draftRepo.findBySequenceGroupIdOrderByChannelAsc(draft.getSequenceGroupId());
            for (OutreachDraft sibling : seq) {
                if (sibling.getStatus() == DraftStatus.SCHEDULED_FOLLOWUP) {
                    if (sibling.getChannel() == DraftChannel.EMAIL_TOUCH_2) {
                        sibling.setScheduledForDate(LocalDate.now().plusDays(touch2Days));
                        draftRepo.save(sibling);
                    } else if (sibling.getChannel() == DraftChannel.EMAIL_TOUCH_3) {
                        sibling.setScheduledForDate(LocalDate.now().plusDays(touch3Days));
                        draftRepo.save(sibling);
                    }
                }
            }
        }

        return draft;
    }

    public OutreachDraft rejectDraft(Long draftId, RejectRequest req, String authenticatedReviewer) {
        if (req == null || req.reason() == null) {
            throw new IllegalArgumentException("A structured rejection reason is required (Section 7 Step 5).");
        }
        OutreachDraft draft = draftRepo.findById(draftId)
                .orElseThrow(() -> new IllegalArgumentException("Draft not found: " + draftId));

        draft.setStatus(DraftStatus.REJECTED);
        draft = draftRepo.save(draft);

        DecisionLog decision = new DecisionLog();
        decision.setDraftId(draft.getId());
        decision.setAccountId(draft.getAccount() != null ? draft.getAccount().getId() : null);
        decision.setOfferLine(draft.getOfferLine());
        decision.setAction("REJECTED");
        decision.setReviewerName(authenticatedReviewer);
        decision.setRejectionReason(req.reason());
        decision.setRejectionNote(req.note());
        decision.setReviewDurationSeconds(req.reviewDurationSeconds());
        decision.setSyncedToHubspot(hubSpotSyncService.logDecisionNote(draft, decision));
        decision = decisionRepo.save(decision);

        // Stage 7 Learning: feed rejection reason into Claude's persistent Memory
        AgentMemoryNote memory = new AgentMemoryNote();
        memory.setOfferLine(draft.getOfferLine());
        memory.setCategory("REJECTION_LESSON");
        memory.setSourceDecisionId(decision.getId());
        memory.setNote(String.format("Rejected (%s) by %s on %s [%s]: %s",
                req.reason().name(),
                authenticatedReviewer,
                draft.getAccount() != null ? draft.getAccount().getCompanyName() : draft.getChannel().name(),
                draft.getChannel().name(),
                req.note() != null && !req.note().isBlank() ? req.note() : "No extra comment"));
        memoryRepo.save(memory);

        // If Touch 1 is rejected for wrong company/person, cancel scheduled follow-ups in the same sequence
        if (draft.getChannel() == DraftChannel.EMAIL_TOUCH_1 && draft.getSequenceGroupId() != null
                && (req.reason() == RejectionReason.WRONG_COMPANY || req.reason() == RejectionReason.WRONG_PERSON
                || req.reason() == RejectionReason.DUPLICATE_OR_DNC)) {
            for (OutreachDraft sibling : draftRepo.findBySequenceGroupIdOrderByChannelAsc(draft.getSequenceGroupId())) {
                if (sibling.getStatus() == DraftStatus.SCHEDULED_FOLLOWUP) {
                    sibling.setStatus(DraftStatus.CANCELLED);
                    draftRepo.save(sibling);
                }
            }
        }

        return draft;
    }

    /**
     * Records manual LinkedIn note copy/send or manual LinkedIn post publishing by a person.
     */
    public OutreachDraft markManualLinkedInAction(Long draftId, String authenticatedReviewer, Integer reviewDurationSeconds) {
        OutreachDraft draft = draftRepo.findById(draftId)
                .orElseThrow(() -> new IllegalArgumentException("Draft not found: " + draftId));

        if (draft.getChannel() == DraftChannel.LINKEDIN_NOTE) {
            draft.setStatus(DraftStatus.MANUAL_COPIED);
        } else if (draft.getChannel() == DraftChannel.LINKEDIN_POST) {
            draft.setStatus(DraftStatus.PUBLISHED);
        } else {
            throw new IllegalArgumentException("Manual LinkedIn action only applies to LinkedIn notes or posts.");
        }

        draft.setApprovedBy(authenticatedReviewer);
        draft.setApprovedAt(LocalDateTime.now());
        draft.setSentAt(LocalDateTime.now());
        draft = draftRepo.save(draft);

        double changeRatio = calculateChangeRatio(safe(draft.getOriginalBody()), safe(draft.getBody()));
        DecisionLog decision = new DecisionLog();
        decision.setDraftId(draft.getId());
        decision.setAccountId(draft.getAccount() != null ? draft.getAccount().getId() : null);
        decision.setOfferLine(draft.getOfferLine());
        decision.setAction(draft.getChannel() == DraftChannel.LINKEDIN_NOTE ? "COPIED_LINKEDIN" : "PUBLISHED_POST");
        decision.setEditSeverity(classifyEditSeverity(changeRatio));
        decision.setEditChangeRatio(changeRatio);
        decision.setReviewerName(authenticatedReviewer);
        decision.setReviewDurationSeconds(reviewDurationSeconds);
        decision.setSyncedToHubspot(hubSpotSyncService.logDecisionNote(draft, decision));
        decisionRepo.save(decision);

        return draft;
    }

    /**
     * CAN-SPAM Opt-Out handler: immediately opts out contact, adds to DNC, cancels pending follow-ups,
     * and syncs opt-out status to HubSpot.
     */
    public Contact handleUnsubscribe(String token) {
        Contact contact = contactRepo.findByUnsubscribeToken(token)
                .orElseThrow(() -> new IllegalArgumentException("Invalid unsubscribe token."));

        contact.setOptedOut(true);
        contact.setOptedOutAt(LocalDateTime.now());
        contact = contactRepo.save(contact);

        complianceService.addOptOutToDnc(contact, "self-unsubscribe");
        hubSpotSyncService.markContactOptedOut(contact);

        // Cancel any pending or scheduled drafts for this contact
        List<OutreachDraft> pending = draftRepo.findByContactIdAndStatusIn(
                contact.getId(), List.of(DraftStatus.PENDING_REVIEW, DraftStatus.APPROVED, DraftStatus.SCHEDULED_FOLLOWUP));
        for (OutreachDraft d : pending) {
            d.setStatus(DraftStatus.CANCELLED);
            draftRepo.save(d);
        }

        for (SendAndReply s : sendRepo.findByContactId(contact.getId())) {
            s.setOptedOut(true);
            sendRepo.save(s);
            hubSpotSyncService.logSendOrReplyNote(s, "OPTED_OUT");
        }

        if (contact.getAccount() != null) {
            Account acc = contact.getAccount();
            acc.setStatus(AccountStatus.OPTED_OUT);
            accountRepo.save(acc);
        }

        return contact;
    }

    public SendAndReply recordEngagementEvent(Long sendId, EngagementEventRequest req) {
        SendAndReply record = sendRepo.findById(sendId)
                .orElseThrow(() -> new IllegalArgumentException("Send record not found: " + sendId));

        if (Boolean.TRUE.equals(req.replied())) {
            record.setReplied(true);
            record.setRepliedAt(LocalDateTime.now());
            if (req.replySnippet() != null) record.setReplySnippet(req.replySnippet());
            updateAccountStatus(record.getAccountId(), AccountStatus.REPLIED);
            cancelScheduledFollowUpsForContact(record.getContactId());
        }
        if (Boolean.TRUE.equals(req.bounced())) {
            record.setBounced(true);
            record.setBounceReason(req.bounceReason());
            cancelScheduledFollowUpsForContact(record.getContactId());
        }
        if (Boolean.TRUE.equals(req.optedOut())) {
            record.setOptedOut(true);
            if (record.getContactId() != null) {
                contactRepo.findById(record.getContactId()).ifPresent(c -> handleUnsubscribe(c.getUnsubscribeToken()));
            }
        }
        if (Boolean.TRUE.equals(req.meetingBooked())) {
            record.setMeetingBooked(true);
            record.setReplied(true);
            updateAccountStatus(record.getAccountId(), AccountStatus.MEETING_BOOKED);
            cancelScheduledFollowUpsForContact(record.getContactId());
        }

        record.setHubspotEngagementId(hubSpotSyncService.logSendOrReplyNote(record, "ENGAGEMENT_UPDATED"));
        return sendRepo.save(record);
    }

    private void updateAccountStatus(Long accountId, AccountStatus status) {
        if (accountId == null) return;
        accountRepo.findById(accountId).ifPresent(a -> {
            a.setStatus(status);
            accountRepo.save(a);
        });
    }

    private void cancelScheduledFollowUpsForContact(Long contactId) {
        if (contactId == null) return;
        for (OutreachDraft d : draftRepo.findByContactIdAndStatusIn(contactId, List.of(DraftStatus.SCHEDULED_FOLLOWUP))) {
            d.setStatus(DraftStatus.CANCELLED);
            draftRepo.save(d);
        }
    }

    public EditSeverity classifyEditSeverity(double changeRatio) {
        if (changeRatio <= 0.001) return EditSeverity.NONE;
        if (changeRatio <= 0.25) return EditSeverity.LIGHT;
        return EditSeverity.HEAVY;
    }

    /**
     * Word-level symmetric diff ratio (0.0 = identical, 1.0 = completely rewritten)
     * used to measure the Section 12 KPI "Drafts approved with light edits (Target: >= 70%)".
     */
    public double calculateChangeRatio(String original, String edited) {
        String a = safe(original).trim();
        String b = safe(edited).trim();
        if (a.equals(b)) return 0.0;
        if (a.isEmpty() || b.isEmpty()) return 1.0;

        String[] wordsA = a.split("\\s+");
        String[] wordsB = b.split("\\s+");
        int maxLen = Math.max(wordsA.length, wordsB.length);
        int matches = 0;
        int minLen = Math.min(wordsA.length, wordsB.length);
        for (int i = 0; i < minLen; i++) {
            if (wordsA[i].equals(wordsB[i])) matches++;
        }
        return Math.max(0.0, Math.min(1.0, 1.0 - ((double) matches / maxLen)));
    }

    private boolean isEmailChannel(DraftChannel channel) {
        return channel == DraftChannel.EMAIL_TOUCH_1
                || channel == DraftChannel.EMAIL_TOUCH_2
                || channel == DraftChannel.EMAIL_TOUCH_3;
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}
