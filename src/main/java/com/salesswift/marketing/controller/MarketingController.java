package com.salesswift.marketing.controller;

import com.salesswift.marketing.dto.ApprovalRequest;
import com.salesswift.marketing.dto.EngagementEventRequest;
import com.salesswift.marketing.dto.RejectRequest;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class MarketingController {

    private final LeadIngestionService ingestionService;
    private final ApprovalDispatchService dispatchService;
    private final ResearcherAgentService researcherAgent;
    private final WriterAgentService writerAgent;
    private final OutreachDraftRepository draftRepo;
    private final AccountRepository accountRepo;
    private final AccountBriefRepository briefRepo;
    private final DecisionLogRepository decisionRepo;
    private final SendAndReplyRepository sendRepo;

    public MarketingController(
            LeadIngestionService ingestionService,
            ApprovalDispatchService dispatchService,
            ResearcherAgentService researcherAgent,
            WriterAgentService writerAgent,
            OutreachDraftRepository draftRepo,
            AccountRepository accountRepo,
            AccountBriefRepository briefRepo,
            DecisionLogRepository decisionRepo,
            SendAndReplyRepository sendRepo) {
        this.ingestionService = ingestionService;
        this.dispatchService = dispatchService;
        this.researcherAgent = researcherAgent;
        this.writerAgent = writerAgent;
        this.draftRepo = draftRepo;
        this.accountRepo = accountRepo;
        this.briefRepo = briefRepo;
        this.decisionRepo = decisionRepo;
        this.sendRepo = sendRepo;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }

    @GetMapping("/auth/me")
    public ResponseEntity<Map<String, Object>> currentUser(Authentication auth) {
        return ResponseEntity.ok(Map.of(
                "username", auth.getName(),
                "roles", auth.getAuthorities().stream().map(a -> a.getAuthority()).toList()
        ));
    }

    /**
     * Imports US/Canada accounts & contacts from CSV (with DNC & GDPR compliance checks).
     */
    @PostMapping("/prospects/import")
    public ResponseEntity<List<Contact>> importLeads(@RequestParam("file") MultipartFile file) throws Exception {
        return ResponseEntity.ok(ingestionService.importCsv(file));
    }

    /**
     * Runs Researcher (>= 70 score) + Writer (3-touch email sequence + LinkedIn note) for a specific account.
     */
    @PostMapping("/drafts/generate/{accountId}")
    public ResponseEntity<List<OutreachDraft>> generateForAccount(@PathVariable Long accountId) {
        Account account = accountRepo.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));
        AccountBrief brief = briefRepo.findFirstByAccountIdOrderByCreatedAtDesc(accountId)
                .orElseGet(() -> researcherAgent.researchAccount(account));
        return ResponseEntity.ok(writerAgent.draftForBrief(brief));
    }

    /**
     * Screen 1: Approval Queue ranked by account ICP score descending (Section 8).
     * Groups drafts by sequence (Email touches + LinkedIn note) alongside account brief & trigger source.
     */
    @GetMapping("/queue")
    public ResponseEntity<List<Map<String, Object>>> getApprovalQueue(
            @RequestParam(defaultValue = "PENDING_REVIEW") DraftStatus status) {
        List<DraftChannel> queueChannels = List.of(
                DraftChannel.EMAIL_TOUCH_1, DraftChannel.EMAIL_TOUCH_2,
                DraftChannel.EMAIL_TOUCH_3, DraftChannel.LINKEDIN_NOTE);

        List<OutreachDraft> drafts = draftRepo.findByStatusAndChannelInOrderByCreatedAtDesc(status, queueChannels);

        // Group by sequenceGroupId (or draft id if ungrouped)
        Map<String, List<OutreachDraft>> grouped = new LinkedHashMap<>();
        for (OutreachDraft d : drafts) {
            String key = d.getSequenceGroupId() != null ? d.getSequenceGroupId() : "draft-" + d.getId();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(d);
        }

        List<Map<String, Object>> queueItems = new ArrayList<>();
        for (var entry : grouped.entrySet()) {
            List<OutreachDraft> groupDrafts = entry.getValue();
            OutreachDraft primary = groupDrafts.get(0);
            Account acc = primary.getAccount();
            // Also fetch scheduled follow-ups in the same sequence so reviewer can preview Email 1/2/3
            List<OutreachDraft> allSequenceDrafts = primary.getSequenceGroupId() != null
                    ? draftRepo.findBySequenceGroupIdOrderByChannelAsc(primary.getSequenceGroupId())
                    : groupDrafts;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sequenceGroupId", entry.getKey());
            item.put("account", acc);
            item.put("contact", primary.getContact());
            item.put("brief", primary.getBrief());
            item.put("offerLine", primary.getOfferLine());
            item.put("offerLineDisplay", primary.getOfferLine().getDisplayName());
            item.put("icpScore", acc != null ? acc.getIcpScore() : 0);
            item.put("drafts", allSequenceDrafts);
            queueItems.add(item);
        }

        // Rank queue strictly by ICP score descending (Section 8)
        queueItems.sort((a, b) -> Integer.compare((int) b.get("icpScore"), (int) a.get("icpScore")));
        return ResponseEntity.ok(queueItems);
    }

    /**
     * Raw drafts list filtered by status (compatible with earlier clients).
     */
    @GetMapping("/drafts")
    public ResponseEntity<List<OutreachDraft>> listDrafts(@RequestParam(defaultValue = "PENDING_REVIEW") DraftStatus status) {
        return ResponseEntity.ok(draftRepo.findByStatusOrderByCreatedAtDesc(status));
    }

    /**
     * Screen 3: Weekly LinkedIn Post Drafts.
     */
    @GetMapping("/posts")
    public ResponseEntity<List<OutreachDraft>> listPostDrafts() {
        return ResponseEntity.ok(draftRepo.findByChannelOrderByCreatedAtDesc(DraftChannel.LINKEDIN_POST));
    }

    @PatchMapping("/drafts/{draftId}/edit")
    public ResponseEntity<OutreachDraft> editDraft(@PathVariable Long draftId, @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(dispatchService.editDraft(draftId, body.get("subject"), body.get("body")));
    }

    @PatchMapping("/drafts/{draftId}/approve")
    public ResponseEntity<OutreachDraft> approve(
            @PathVariable Long draftId,
            @RequestBody(required = false) ApprovalRequest req,
            Authentication auth) {
        return ResponseEntity.ok(dispatchService.approveDraft(draftId, req, auth.getName()));
    }

    @PostMapping("/outreach/send/{draftId}")
    public ResponseEntity<OutreachDraft> send(@PathVariable Long draftId) {
        return ResponseEntity.ok(dispatchService.sendApprovedDraft(draftId));
    }

    @PatchMapping("/drafts/{draftId}/reject")
    public ResponseEntity<OutreachDraft> reject(
            @PathVariable Long draftId,
            @RequestBody RejectRequest req,
            Authentication auth) {
        return ResponseEntity.ok(dispatchService.rejectDraft(draftId, req, auth.getName()));
    }

    @PostMapping("/drafts/{draftId}/linkedin-manual")
    public ResponseEntity<OutreachDraft> markLinkedInManual(
            @PathVariable Long draftId,
            @RequestParam(required = false) Integer reviewDurationSeconds,
            Authentication auth) {
        return ResponseEntity.ok(dispatchService.markManualLinkedInAction(draftId, auth.getName(), reviewDurationSeconds));
    }

    @GetMapping("/decisions")
    public ResponseEntity<List<DecisionLog>> listDecisions() {
        return ResponseEntity.ok(decisionRepo.findAllByOrderByDecidedAtDesc());
    }

    @GetMapping("/sends")
    public ResponseEntity<List<SendAndReply>> listSends() {
        return ResponseEntity.ok(sendRepo.findAllByOrderBySentAtDesc());
    }

    @PatchMapping("/sends/{sendId}/engagement")
    public ResponseEntity<SendAndReply> updateEngagement(
            @PathVariable Long sendId,
            @RequestBody EngagementEventRequest req) {
        return ResponseEntity.ok(dispatchService.recordEngagementEvent(sendId, req));
    }

    /**
     * Public CAN-SPAM Unsubscribe Endpoint (Section 5: "Email law is followed").
     */
    @GetMapping(value = "/unsubscribe/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> unsubscribe(@PathVariable String token) {
        Contact contact = dispatchService.handleUnsubscribe(token);
        String html = """
                <!DOCTYPE html>
                <html><head><meta charset="utf-8"><title>Unsubscribed — Teqtron</title>
                <style>body{font-family:system-ui,sans-serif;max-width:520px;margin:80px auto;padding:24px;color:#1e293b;}
                .card{border:1px solid #cbd5e1;border-radius:10px;padding:28px;background:#f8fafc;}</style></head>
                <body><div class="card">
                <h2>You have been unsubscribed</h2>
                <p><strong>%s</strong> has been removed from Teqtron outreach and added to our Do-Not-Contact list immediately.</p>
                <p style="color:#64748b;font-size:13px;">Teqtron Inc.</p>
                </div></body></html>
                """.formatted(contact.getEmail());
        return ResponseEntity.ok(html);
    }
}
