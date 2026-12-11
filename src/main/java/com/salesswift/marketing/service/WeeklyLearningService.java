package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.ClaudeApiClient.ClaudeOptions;
import com.salesswift.marketing.service.ClaudeApiClient.ModelTier;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.IsoFields;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Stage 7 & Section 7 Step 8:
 * Weekly learning loop that summarizes approval rates, light edits, rejection reasons, and replies,
 * and proposes concrete scoring & prompt changes for human reviewers to accept or dismiss.
 */
@Service
public class WeeklyLearningService {

    private static final Logger log = LoggerFactory.getLogger(WeeklyLearningService.class);

    private final DecisionLogRepository decisionRepo;
    private final SendAndReplyRepository sendRepo;
    private final WeeklyProposalRepository proposalRepo;
    private final AgentMemoryRepository memoryRepo;
    private final ClaudeApiClient claudeClient;

    public WeeklyLearningService(
            DecisionLogRepository decisionRepo,
            SendAndReplyRepository sendRepo,
            WeeklyProposalRepository proposalRepo,
            AgentMemoryRepository memoryRepo,
            ClaudeApiClient claudeClient) {
        this.decisionRepo = decisionRepo;
        this.sendRepo = sendRepo;
        this.proposalRepo = proposalRepo;
        this.memoryRepo = memoryRepo;
        this.claudeClient = claudeClient;
    }

    @Scheduled(cron = "${teqtron.schedule.weekly-learning-cron:0 0 8 * * FRI}")
    public WeeklyProposal generateWeeklyProposal() {
        LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
        List<DecisionLog> decisions = decisionRepo.findByDecidedAtAfterOrderByDecidedAtDesc(weekAgo);
        List<SendAndReply> sends = sendRepo.findAllByOrderBySentAtDesc().stream()
                .filter(s -> s.getSentAt() != null && s.getSentAt().isAfter(weekAgo))
                .toList();

        long approved = decisions.stream().filter(d -> d.getAction().contains("APPROVED")).count();
        long lightEdits = decisions.stream()
                .filter(d -> d.getAction().contains("APPROVED")
                        && (d.getEditSeverity() == EditSeverity.NONE || d.getEditSeverity() == EditSeverity.LIGHT))
                .count();
        long rejected = decisions.stream().filter(d -> "REJECTED".equals(d.getAction())).count();
        long replies = sends.stream().filter(SendAndReply::isReplied).count();
        long meetings = sends.stream().filter(SendAndReply::isMeetingBooked).count();

        Map<String, Long> rejectionCounts = decisions.stream()
                .filter(d -> d.getRejectionReason() != null)
                .collect(Collectors.groupingBy(d -> d.getRejectionReason().name(), Collectors.counting()));

        String rejectionNotes = decisions.stream()
                .filter(d -> "REJECTED".equals(d.getAction()))
                .map(d -> "- [" + d.getOfferLine() + " | " + d.getRejectionReason() + "] " + d.getRejectionNote())
                .limit(20)
                .collect(Collectors.joining("\n"));

        LocalDate now = LocalDate.now();
        String weekLabel = now.getYear() + "-W" + String.format("%02d", now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));

        String summary = String.format(
                "Week %s: %d approved (%d%% light/no edits), %d rejected, %d sent, %d replies, %d meetings. Rejection breakdown: %s",
                weekLabel, approved, approved > 0 ? Math.round((lightEdits * 100.0) / approved) : 0,
                rejected, sends.size(), replies, meetings, rejectionCounts);

        String scoringChanges;
        String promptChanges;

        if (claudeClient.isConfigured() && (!decisions.isEmpty() || !sends.isEmpty())) {
            try {
                String system = """
                        You are the Teqtron Weekly Learning Analyst.
                        Review the week's approval metrics and rejection notes, then propose concise, actionable adjustments
                        to ICP scoring weights and Writer prompt/skill instructions for human review.
                        Return ONLY JSON: { "scoringChanges": "...", "promptChanges": "..." }
                        """;
                String user = summary + "\n\nRejection Notes:\n" + (rejectionNotes.isBlank() ? "None" : rejectionNotes);
                var res = claudeClient.complete(system, user,
                        new ClaudeOptions(ModelTier.STRONG, false, false, false, false, false, null));
                JsonNode json = claudeClient.parseJsonResponse(res.text());
                scoringChanges = json.path("scoringChanges").asText("Maintain current Fit/Intent/Timing thresholds.");
                promptChanges = json.path("promptChanges").asText("Maintain current Teqtron email and LinkedIn skills.");
            } catch (Exception ex) {
                log.warn("Claude weekly learning summary failed, using deterministic analysis: {}", ex.getMessage());
                scoringChanges = buildDeterministicScoringSuggestion(rejectionCounts);
                promptChanges = buildDeterministicPromptSuggestion(rejectionCounts);
            }
        } else {
            scoringChanges = buildDeterministicScoringSuggestion(rejectionCounts);
            promptChanges = buildDeterministicPromptSuggestion(rejectionCounts);
        }

        WeeklyProposal proposal = new WeeklyProposal();
        proposal.setWeekLabel(weekLabel);
        proposal.setSummary(summary);
        proposal.setProposedScoringChanges(scoringChanges);
        proposal.setProposedPromptChanges(promptChanges);
        proposal.setStatus("PENDING");
        return proposalRepo.save(proposal);
    }

    public WeeklyProposal reviewProposal(Long proposalId, boolean accept, String reviewerName) {
        WeeklyProposal proposal = proposalRepo.findById(proposalId)
                .orElseThrow(() -> new IllegalArgumentException("WeeklyProposal not found: " + proposalId));
        proposal.setStatus(accept ? "ACCEPTED" : "DISMISSED");
        proposal.setReviewedBy(reviewerName);
        proposal.setReviewedAt(LocalDateTime.now());
        proposal = proposalRepo.save(proposal);

        if (accept) {
            AgentMemoryNote note = new AgentMemoryNote();
            note.setCategory("SCORING_LESSON");
            note.setNote("Accepted weekly proposal (" + proposal.getWeekLabel() + "): "
                    + proposal.getProposedScoringChanges() + " | Prompt updates: " + proposal.getProposedPromptChanges());
            memoryRepo.save(note);
        }
        return proposal;
    }

    private String buildDeterministicScoringSuggestion(Map<String, Long> rejections) {
        if (rejections.getOrDefault("WRONG_COMPANY", 0L) > 0) {
            return "Tighten Fit scoring (40 pts) on ERP/PLM tech stack verification and penalize non-target industries.";
        }
        if (rejections.getOrDefault("BAD_TIMING", 0L) > 0) {
            return "Increase weight on fresh job postings and active migration signals (< 30 days old).";
        }
        return "Keep current 70-point research threshold and prioritize signals producing replies.";
    }

    private String buildDeterministicPromptSuggestion(Map<String, Long> rejections) {
        if (rejections.getOrDefault("WRONG_CLAIM", 0L) > 0) {
            return "Reinforce strict Knowledge Base quoting rule in teqtron-cold-email.md and require explicit proof citations.";
        }
        if (rejections.getOrDefault("WRONG_TONE", 0L) > 0) {
            return "Shorten Touch 1 opening paragraphs and keep tone strictly peer-to-peer and engineering-focused.";
        }
        return "Current Teqtron skills are performing steadily; continue monitoring light-edit approval rate against the 70% target.";
    }
}
