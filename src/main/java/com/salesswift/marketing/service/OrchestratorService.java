package com.salesswift.marketing.service;

import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Orchestrator (Section 6 & 7):
 * - Runs daily at 06:00 (queue ready by 08:00)
 * - Loads ICPs for all 4 offer lines, DNC rules, and memory
 * - Coordinates Prospector -> Researcher (score >= 70) -> Writer
 * - Queues due Day-4 / Day-8 follow-up emails into PENDING_REVIEW (never auto-sends!)
 * - Generates weekly LinkedIn post drafts
 */
@Service
public class OrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(OrchestratorService.class);

    private final OfferLineIcpRepository icpRepo;
    private final AgentMemoryRepository memoryRepo;
    private final ProspectorAgentService prospectorAgent;
    private final ResearcherAgentService researcherAgent;
    private final WriterAgentService writerAgent;
    private final OutreachDraftRepository draftRepo;
    private final SendAndReplyRepository sendRepo;
    private final DailyRunLogRepository runLogRepo;

    public OrchestratorService(
            OfferLineIcpRepository icpRepo,
            AgentMemoryRepository memoryRepo,
            ProspectorAgentService prospectorAgent,
            ResearcherAgentService researcherAgent,
            WriterAgentService writerAgent,
            OutreachDraftRepository draftRepo,
            SendAndReplyRepository sendRepo,
            DailyRunLogRepository runLogRepo) {
        this.icpRepo = icpRepo;
        this.memoryRepo = memoryRepo;
        this.prospectorAgent = prospectorAgent;
        this.researcherAgent = researcherAgent;
        this.writerAgent = writerAgent;
        this.draftRepo = draftRepo;
        this.sendRepo = sendRepo;
        this.runLogRepo = runLogRepo;
    }

    @Scheduled(cron = "${teqtron.schedule.daily-cron:0 0 6 * * *}")
    public DailyRunLog runDailyPipeline() {
        DailyRunLog runLog = new DailyRunLog();
        runLog.setRunType("DAILY_PIPELINE");
        runLog.setStartedAt(LocalDateTime.now());
        runLog.setStatus("RUNNING");
        runLog = runLogRepo.save(runLog);

        int totalScanned = 0;
        int totalQualified = 0;
        int totalDroppedDnc = 0;
        int totalDroppedGeo = 0;
        int totalDrafts = 0;

        try {
            List<OfferLineIcp> activeIcps = icpRepo.findByPilotEnabledTrue();
            List<AgentMemoryNote> recentMemory = memoryRepo.findTop30ByActiveTrueOrderByCreatedAtDesc();

            for (OfferLineIcp icp : activeIcps) {
                var outcome = prospectorAgent.prospectForOfferLine(icp, recentMemory);
                totalScanned += outcome.scanned();
                totalQualified += outcome.qualified();
                totalDroppedDnc += outcome.droppedDnc();
                totalDroppedGeo += outcome.droppedGeo();

                for (Account qualifiedAccount : outcome.qualifiedAccounts()) {
                    try {
                        AccountBrief brief = researcherAgent.researchAccount(qualifiedAccount);
                        List<OutreachDraft> drafts = writerAgent.draftForBrief(brief);
                        totalDrafts += drafts.size();
                    } catch (Exception ex) {
                        log.warn("Pipeline failed on account {}: {}", qualifiedAccount.getCompanyName(), ex.getMessage());
                    }
                }
            }

            runLog.setAccountsScanned(totalScanned);
            runLog.setAccountsQualified(totalQualified);
            runLog.setAccountsDroppedDnc(totalDroppedDnc);
            runLog.setAccountsDroppedGeo(totalDroppedGeo);
            runLog.setDraftsCreated(totalDrafts);
            runLog.setStatus("COMPLETED");
            runLog.setSummary("Daily run finished across " + activeIcps.size()
                    + " offer lines: scanned=" + totalScanned
                    + ", qualified(>=70)=" + totalQualified
                    + ", drafts=" + totalDrafts);
        } catch (Exception ex) {
            runLog.setStatus("FAILED");
            runLog.setSummary("Daily run failed: " + ex.getMessage());
            log.error("Daily pipeline run failed", ex);
        } finally {
            runLog.setCompletedAt(LocalDateTime.now());
            runLog = runLogRepo.save(runLog);
        }

        return runLog;
    }

    /**
     * Section 7 Step 7: "Follow-ups wait in the queue for approval like any other draft."
     * Moves due Touch 2 / Touch 3 follow-ups into PENDING_REVIEW ONLY when Touch 1 was sent
     * and the contact has NOT replied, bounced, or opted out.
     */
    @Scheduled(cron = "${teqtron.schedule.followups-cron:0 30 6 * * *}")
    public int promoteDueFollowUpsToApprovalQueue() {
        List<OutreachDraft> due = draftRepo.findByStatusAndScheduledForDateLessThanEqual(
                DraftStatus.SCHEDULED_FOLLOWUP, LocalDate.now());
        int promoted = 0;

        for (OutreachDraft followUp : due) {
            Contact contact = followUp.getContact();
            if (contact == null || contact.isOptedOut()) {
                followUp.setStatus(DraftStatus.CANCELLED);
                draftRepo.save(followUp);
                continue;
            }

            // Ensure prior touch in this sequence was actually sent
            List<OutreachDraft> sequence = draftRepo.findBySequenceGroupIdOrderByChannelAsc(followUp.getSequenceGroupId());
            boolean touch1Sent = sequence.stream()
                    .anyMatch(d -> d.getChannel() == DraftChannel.EMAIL_TOUCH_1 && d.getStatus() == DraftStatus.SENT);
            if (!touch1Sent) {
                continue;
            }

            // Check if contact already replied, bounced, or opted out
            List<SendAndReply> history = sendRepo.findByContactId(contact.getId());
            boolean stopSequence = history.stream()
                    .anyMatch(h -> h.isReplied() || h.isBounced() || h.isOptedOut() || h.isMeetingBooked());
            if (stopSequence) {
                followUp.setStatus(DraftStatus.CANCELLED);
                draftRepo.save(followUp);
                continue;
            }

            followUp.setStatus(DraftStatus.PENDING_REVIEW);
            draftRepo.save(followUp);
            promoted++;
        }

        if (promoted > 0) {
            log.info("Promoted {} due follow-up drafts into the Approval Queue.", promoted);
        }
        return promoted;
    }

    /**
     * Weekly LinkedIn post drafts (Section 6 & 8: Post drafts screen).
     * Always goes to PENDING_REVIEW; a person publishes by hand.
     */
    @Scheduled(cron = "${teqtron.schedule.weekly-posts-cron:0 0 7 * * MON}")
    public int generateWeeklyLinkedInPosts() {
        List<OfferLineIcp> activeIcps = icpRepo.findByPilotEnabledTrue();
        int created = 0;
        for (OfferLineIcp icp : activeIcps) {
            String author = icp.getPrimaryReviewer() != null
                    ? "Teqtron Company Page (" + icp.getPrimaryReviewer() + ")"
                    : "Teqtron Company Page";
            writerAgent.draftWeeklyLinkedInPost(icp.getOfferLine(), author);
            created++;
        }
        DailyRunLog logEntry = new DailyRunLog();
        logEntry.setRunType("WEEKLY_POSTS");
        logEntry.setDraftsCreated(created);
        logEntry.setStatus("COMPLETED");
        logEntry.setSummary("Drafted " + created + " weekly LinkedIn posts for review.");
        logEntry.setCompletedAt(LocalDateTime.now());
        runLogRepo.save(logEntry);
        return created;
    }
}
