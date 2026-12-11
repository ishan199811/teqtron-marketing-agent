package com.salesswift.marketing.service;

import com.salesswift.marketing.dto.PilotMetricsDto;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Computes all 6 Section 12 Pilot Success Measures:
 * 1. Drafts approved with light edits (Target >= 70%)
 * 2. Reviewer time per approved draft (Target < 3 min / 180s)
 * 3. Messages sent without approval (Target: 0)
 * 4. Bounce rate (Target < 3%)
 * 5. Replies and meetings booked by offer line
 * 6. Claude, Apollo, and HubSpot costs tracked per meeting booked
 */
@Service
public class PilotMetricsService {

    private final OutreachDraftRepository draftRepo;
    private final DecisionLogRepository decisionRepo;
    private final SendAndReplyRepository sendRepo;
    private final AccountRepository accountRepo;
    private final ApiCostLogRepository costRepo;
    private final ComplianceService complianceService;

    public PilotMetricsService(
            OutreachDraftRepository draftRepo,
            DecisionLogRepository decisionRepo,
            SendAndReplyRepository sendRepo,
            AccountRepository accountRepo,
            ApiCostLogRepository costRepo,
            ComplianceService complianceService) {
        this.draftRepo = draftRepo;
        this.decisionRepo = decisionRepo;
        this.sendRepo = sendRepo;
        this.accountRepo = accountRepo;
        this.costRepo = costRepo;
        this.complianceService = complianceService;
    }

    public PilotMetricsDto computeMetrics() {
        List<DraftChannel> outreachChannels = List.of(
                DraftChannel.EMAIL_TOUCH_1, DraftChannel.EMAIL_TOUCH_2,
                DraftChannel.EMAIL_TOUCH_3, DraftChannel.LINKEDIN_NOTE);

        long draftsWaiting = draftRepo.countByStatusAndChannelIn(DraftStatus.PENDING_REVIEW, outreachChannels);
        long postDraftsWaiting = draftRepo.countByStatusAndChannelIn(DraftStatus.PENDING_REVIEW, List.of(DraftChannel.LINKEDIN_POST));

        LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
        List<DecisionLog> allDecisions = decisionRepo.findAllByOrderByDecidedAtDesc();

        long approvedThisWeek = allDecisions.stream()
                .filter(d -> d.getDecidedAt() != null && d.getDecidedAt().isAfter(weekAgo))
                .filter(this::isApprovalAction)
                .count();

        List<DecisionLog> allApprovals = allDecisions.stream().filter(this::isApprovalAction).toList();
        long totalApproved = allApprovals.size();
        long totalRejected = allDecisions.stream().filter(d -> "REJECTED".equals(d.getAction())).count();

        long lightOrNoEdits = allApprovals.stream()
                .filter(d -> d.getEditSeverity() == EditSeverity.NONE || d.getEditSeverity() == EditSeverity.LIGHT)
                .count();
        double lightEditPct = totalApproved > 0 ? round1((lightOrNoEdits * 100.0) / totalApproved) : 0.0;

        double avgReviewSeconds = allApprovals.stream()
                .filter(d -> d.getReviewDurationSeconds() != null && d.getReviewDurationSeconds() > 0)
                .mapToInt(DecisionLog::getReviewDurationSeconds)
                .average()
                .orElse(0.0);

        List<SendAndReply> allSends = sendRepo.findAllByOrderBySentAtDesc();
        long totalEmailsSent = allSends.size();
        long totalBounced = allSends.stream().filter(SendAndReply::isBounced).count();
        double bounceRatePct = totalEmailsSent > 0 ? round1((totalBounced * 100.0) / totalEmailsSent) : 0.0;
        long totalReplies = allSends.stream().filter(SendAndReply::isReplied).count();
        long totalMeetings = allSends.stream().filter(SendAndReply::isMeetingBooked).count();
        long totalOptOuts = allSends.stream().filter(SendAndReply::isOptedOut).count();

        // Audit verification: verify zero sent drafts lack an approver
        long unapprovedSends = draftRepo.findByStatusOrderByCreatedAtDesc(DraftStatus.SENT).stream()
                .filter(d -> d.getApprovedBy() == null || d.getApprovedBy().isBlank())
                .count();

        List<ApiCostLog> costs = costRepo.findAllByOrderByLoggedAtDesc();
        double claudeUsd = round2(costs.stream().filter(c -> "CLAUDE".equals(c.getProvider())).mapToDouble(ApiCostLog::getEstimatedUsd).sum());
        double apolloUsd = round2(costs.stream().filter(c -> "APOLLO".equals(c.getProvider())).mapToDouble(ApiCostLog::getEstimatedUsd).sum());
        double hubspotUsd = round2(costs.stream().filter(c -> "HUBSPOT".equals(c.getProvider())).mapToDouble(ApiCostLog::getEstimatedUsd).sum());
        double totalSpend = round2(claudeUsd + apolloUsd + hubspotUsd);
        Double costPerMeeting = totalMeetings > 0 ? round2(totalSpend / totalMeetings) : null;

        Map<String, Long> rejectionBreakdown = allDecisions.stream()
                .filter(d -> "REJECTED".equals(d.getAction()) && d.getRejectionReason() != null)
                .collect(Collectors.groupingBy(d -> d.getRejectionReason().name(), Collectors.counting()));

        List<Account> allAccounts = accountRepo.findAll();
        Map<String, PilotMetricsDto.OfferLineStats> byOffer = new LinkedHashMap<>();
        for (OfferLine line : OfferLine.values()) {
            long accCount = allAccounts.stream().filter(a -> a.getOfferLine() == line).count();
            long sentCount = allSends.stream().filter(s -> s.getOfferLine() == line).count();
            long repCount = allSends.stream().filter(s -> s.getOfferLine() == line && s.isReplied()).count();
            long mtgCount = allSends.stream().filter(s -> s.getOfferLine() == line && s.isMeetingBooked()).count();
            byOffer.put(line.name(), new PilotMetricsDto.OfferLineStats(
                    line.getDisplayName(), accCount, sentCount, repCount, mtgCount));
        }

        return new PilotMetricsDto(
                complianceService.isDryRunMode(),
                draftsWaiting,
                postDraftsWaiting,
                approvedThisWeek,
                totalApproved,
                totalRejected,
                lightEditPct,
                70.0,
                round1(avgReviewSeconds),
                180.0,
                unapprovedSends,
                totalEmailsSent,
                totalBounced,
                bounceRatePct,
                3.0,
                totalReplies,
                totalMeetings,
                totalOptOuts,
                claudeUsd,
                apolloUsd,
                hubspotUsd,
                totalSpend,
                costPerMeeting,
                rejectionBreakdown,
                byOffer
        );
    }

    private boolean isApprovalAction(DecisionLog d) {
        String a = d.getAction();
        return "APPROVED".equals(a) || "EDITED_AND_APPROVED".equals(a)
                || "COPIED_LINKEDIN".equals(a) || "PUBLISHED_POST".equals(a);
    }

    private double round1(double v) { return Math.round(v * 10.0) / 10.0; }
    private double round2(double v) { return Math.round(v * 100.0) / 100.0; }
}
