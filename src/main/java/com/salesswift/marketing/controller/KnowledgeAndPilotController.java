package com.salesswift.marketing.controller;

import com.salesswift.marketing.config.TeqtronSeedDataInitializer;
import com.salesswift.marketing.dto.PilotMetricsDto;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * REST APIs for Approval Desk Screens 2, 4, and 5:
 * - Screen 2: Accounts (with signals, contacts, briefs, decisions, HubSpot sync)
 * - Screen 4: Knowledge Base, 4 Offer Line ICPs, Do-Not-Contact list, Sending Inboxes
 * - Screen 5: Pilot Results, Daily Run Logs, Weekly Learning Proposals, Dry-Run Toggle
 */
@RestController
@RequestMapping("/api/v1")
public class KnowledgeAndPilotController {

    private final AccountRepository accountRepo;
    private final ContactRepository contactRepo;
    private final SignalRepository signalRepo;
    private final AccountBriefRepository briefRepo;
    private final OutreachDraftRepository draftRepo;
    private final DecisionLogRepository decisionRepo;
    private final SendAndReplyRepository sendRepo;
    private final OfferLineIcpRepository icpRepo;
    private final KnowledgeBaseService knowledgeService;
    private final DoNotContactRepository dncRepo;
    private final SendingInboxRepository inboxRepo;
    private final DailyRunLogRepository runLogRepo;
    private final AgentMemoryRepository memoryRepo;
    private final WeeklyProposalRepository proposalRepo;
    private final OrchestratorService orchestratorService;
    private final WeeklyLearningService weeklyLearningService;
    private final PilotMetricsService pilotMetricsService;
    private final ComplianceService complianceService;
    private final GmailSenderService gmailSenderService;
    private final TeqtronSeedDataInitializer seedInitializer;

    public KnowledgeAndPilotController(
            AccountRepository accountRepo,
            ContactRepository contactRepo,
            SignalRepository signalRepo,
            AccountBriefRepository briefRepo,
            OutreachDraftRepository draftRepo,
            DecisionLogRepository decisionRepo,
            SendAndReplyRepository sendRepo,
            OfferLineIcpRepository icpRepo,
            KnowledgeBaseService knowledgeService,
            DoNotContactRepository dncRepo,
            SendingInboxRepository inboxRepo,
            DailyRunLogRepository runLogRepo,
            AgentMemoryRepository memoryRepo,
            WeeklyProposalRepository proposalRepo,
            OrchestratorService orchestratorService,
            WeeklyLearningService weeklyLearningService,
            PilotMetricsService pilotMetricsService,
            ComplianceService complianceService,
            GmailSenderService gmailSenderService,
            TeqtronSeedDataInitializer seedInitializer) {
        this.accountRepo = accountRepo;
        this.contactRepo = contactRepo;
        this.signalRepo = signalRepo;
        this.briefRepo = briefRepo;
        this.draftRepo = draftRepo;
        this.decisionRepo = decisionRepo;
        this.sendRepo = sendRepo;
        this.icpRepo = icpRepo;
        this.knowledgeService = knowledgeService;
        this.dncRepo = dncRepo;
        this.inboxRepo = inboxRepo;
        this.runLogRepo = runLogRepo;
        this.memoryRepo = memoryRepo;
        this.proposalRepo = proposalRepo;
        this.orchestratorService = orchestratorService;
        this.weeklyLearningService = weeklyLearningService;
        this.pilotMetricsService = pilotMetricsService;
        this.complianceService = complianceService;
        this.gmailSenderService = gmailSenderService;
        this.seedInitializer = seedInitializer;
    }

    // =========================================================================
    // Screen 2: Accounts & Full History
    // =========================================================================
    @GetMapping("/accounts")
    public ResponseEntity<List<Account>> listAccounts(
            @RequestParam(required = false) OfferLine offerLine,
            @RequestParam(required = false) AccountStatus status) {
        if (offerLine != null) {
            return ResponseEntity.ok(accountRepo.findByOfferLineOrderByIcpScoreDesc(offerLine));
        }
        if (status != null) {
            return ResponseEntity.ok(accountRepo.findByStatusOrderByIcpScoreDesc(status));
        }
        return ResponseEntity.ok(accountRepo.findAllByOrderByIcpScoreDescUpdatedAtDesc());
    }

    @GetMapping("/accounts/{accountId}")
    public ResponseEntity<Map<String, Object>> getAccountDetail(@PathVariable Long accountId) {
        Account account = accountRepo.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("account", account);
        detail.put("contacts", contactRepo.findByAccountId(accountId));
        detail.put("signals", signalRepo.findByAccountIdOrderByDateFoundDesc(accountId));
        detail.put("briefs", briefRepo.findByAccountIdOrderByCreatedAtDesc(accountId));
        detail.put("drafts", draftRepo.findByAccountIdOrderByCreatedAtDesc(accountId));
        detail.put("decisions", decisionRepo.findByAccountIdOrderByDecidedAtDesc(accountId));
        detail.put("sends", sendRepo.findByAccountIdOrderBySentAtDesc(accountId));
        return ResponseEntity.ok(detail);
    }

    // =========================================================================
    // Screen 4: Knowledge Base, 4 Offer Line ICPs, Do-Not-Contact, Sending Inboxes
    // =========================================================================
    @GetMapping("/icps")
    public ResponseEntity<List<OfferLineIcp>> listIcps() {
        return ResponseEntity.ok(icpRepo.findAll());
    }

    @PutMapping("/icps/{id}")
    public ResponseEntity<OfferLineIcp> updateIcp(@PathVariable Long id, @RequestBody OfferLineIcp updated) {
        OfferLineIcp existing = icpRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("ICP not found: " + id));
        existing.setBuyerPersonas(updated.getBuyerPersonas());
        existing.setTargetSignals(updated.getTargetSignals());
        existing.setApprovedProofSummary(updated.getApprovedProofSummary());
        existing.setSearchKeywords(updated.getSearchKeywords());
        existing.setWeeklyAccountTarget(updated.getWeeklyAccountTarget());
        existing.setPilotEnabled(updated.isPilotEnabled());
        existing.setPrimaryReviewer(updated.getPrimaryReviewer());
        existing.setBackupReviewer(updated.getBackupReviewer());
        existing.setSignedOffByLead(updated.isSignedOffByLead());
        return ResponseEntity.ok(icpRepo.save(existing));
    }

    @GetMapping("/knowledge")
    public ResponseEntity<List<KnowledgeItem>> listKnowledge() {
        return ResponseEntity.ok(knowledgeService.getAllActive());
    }

    @PostMapping("/knowledge")
    public ResponseEntity<KnowledgeItem> addKnowledge(@RequestBody KnowledgeItem item, Authentication auth) {
        item.setApprovedByLead(auth.getName());
        item.setActive(true);
        return ResponseEntity.ok(knowledgeService.save(item));
    }

    @DeleteMapping("/knowledge/{id}")
    public ResponseEntity<Map<String, String>> deleteKnowledge(@PathVariable Long id) {
        knowledgeService.deactivate(id);
        return ResponseEntity.ok(Map.of("status", "deactivated"));
    }

    @GetMapping("/dnc")
    public ResponseEntity<List<DoNotContactEntry>> listDnc() {
        return ResponseEntity.ok(dncRepo.findAllByOrderByCreatedAtDesc());
    }

    @PostMapping("/dnc")
    public ResponseEntity<DoNotContactEntry> addDnc(@RequestBody DoNotContactEntry entry, Authentication auth) {
        entry.setAddedBy(auth.getName());
        return ResponseEntity.ok(dncRepo.save(entry));
    }

    @DeleteMapping("/dnc/{id}")
    public ResponseEntity<Map<String, String>> deleteDnc(@PathVariable Long id) {
        dncRepo.deleteById(id);
        return ResponseEntity.ok(Map.of("status", "removed"));
    }

    @GetMapping("/inboxes")
    public ResponseEntity<List<SendingInbox>> listInboxes() {
        return ResponseEntity.ok(inboxRepo.findAll());
    }

    @PostMapping("/inboxes")
    public ResponseEntity<SendingInbox> saveInbox(@RequestBody SendingInbox inbox) {
        return ResponseEntity.ok(inboxRepo.save(inbox));
    }

    @PutMapping("/inboxes/{id}")
    public ResponseEntity<SendingInbox> updateInbox(@PathVariable Long id, @RequestBody SendingInbox updated) {
        SendingInbox inbox = inboxRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Inbox not found: " + id));
        inbox.setDisplayName(updated.getDisplayName());
        inbox.setSendingDomain(updated.getSendingDomain());
        inbox.setDailyCap(updated.getDailyCap());
        inbox.setSpfVerified(updated.isSpfVerified());
        inbox.setDkimVerified(updated.isDkimVerified());
        inbox.setDmarcVerified(updated.isDmarcVerified());
        inbox.setWarmed(updated.isWarmed());
        inbox.setActive(updated.isActive());
        return ResponseEntity.ok(inboxRepo.save(inbox));
    }

    // =========================================================================
    // Screen 5: Pilot Results, Orchestrator Triggers, Weekly Learning, Memory
    // =========================================================================
    @GetMapping("/pilot/metrics")
    public ResponseEntity<PilotMetricsDto> getPilotMetrics() {
        return ResponseEntity.ok(pilotMetricsService.computeMetrics());
    }

    @GetMapping("/pilot/runs")
    public ResponseEntity<List<DailyRunLog>> getRecentRuns() {
        return ResponseEntity.ok(runLogRepo.findTop20ByOrderByStartedAtDesc());
    }

    @PostMapping("/pilot/runs/daily")
    public ResponseEntity<DailyRunLog> triggerDailyRun() {
        return ResponseEntity.ok(orchestratorService.runDailyPipeline());
    }

    @PostMapping("/pilot/runs/followups")
    public ResponseEntity<Map<String, Integer>> triggerFollowUps() {
        return ResponseEntity.ok(Map.of("promoted", orchestratorService.promoteDueFollowUpsToApprovalQueue()));
    }

    @PostMapping("/pilot/runs/weekly-posts")
    public ResponseEntity<Map<String, Integer>> triggerWeeklyPosts() {
        return ResponseEntity.ok(Map.of("created", orchestratorService.generateWeeklyLinkedInPosts()));
    }

    @PostMapping("/pilot/runs/poll-inbox")
    public ResponseEntity<Map<String, Integer>> triggerInboxPoll() {
        return ResponseEntity.ok(Map.of("updated", gmailSenderService.pollGmailThreadsForRepliesAndBounces()));
    }

    @GetMapping("/pilot/learning/proposals")
    public ResponseEntity<List<WeeklyProposal>> listWeeklyProposals() {
        return ResponseEntity.ok(proposalRepo.findAllByOrderByCreatedAtDesc());
    }

    @PostMapping("/pilot/learning/generate")
    public ResponseEntity<WeeklyProposal> triggerWeeklyLearning() {
        return ResponseEntity.ok(weeklyLearningService.generateWeeklyProposal());
    }

    @PostMapping("/pilot/learning/proposals/{id}/review")
    public ResponseEntity<WeeklyProposal> reviewProposal(
            @PathVariable Long id,
            @RequestParam boolean accept,
            Authentication auth) {
        return ResponseEntity.ok(weeklyLearningService.reviewProposal(id, accept, auth.getName()));
    }

    @GetMapping("/pilot/memory")
    public ResponseEntity<List<AgentMemoryNote>> listMemory() {
        return ResponseEntity.ok(memoryRepo.findTop30ByActiveTrueOrderByCreatedAtDesc());
    }

    @PutMapping("/pilot/dry-run")
    public ResponseEntity<Map<String, Boolean>> toggleDryRun(@RequestParam boolean enabled) {
        complianceService.setDryRunMode(enabled);
        return ResponseEntity.ok(Map.of("dryRunMode", complianceService.isDryRunMode()));
    }

    @PostMapping("/pilot/seed-demo")
    public ResponseEntity<Map<String, Object>> seedDemoData() {
        int created = seedInitializer.seedIllustrativePilotDemoData();
        return ResponseEntity.ok(Map.of("status", "ok", "draftsCreated", created));
    }
}
