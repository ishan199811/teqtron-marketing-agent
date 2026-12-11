package com.salesswift.marketing.dto;

import java.util.Map;

public record PilotMetricsDto(
        boolean dryRunMode,
        long draftsWaiting,
        long postDraftsWaiting,
        long approvedThisWeek,
        long totalApproved,
        long totalRejected,
        double lightEditApprovalRatePct,
        double targetLightEditPct,
        double avgReviewerTimeSeconds,
        double targetReviewerTimeSeconds,
        long messagesSentWithoutApproval,
        long totalEmailsSent,
        long totalBounced,
        double bounceRatePct,
        double targetMaxBounceRatePct,
        long totalReplies,
        long totalMeetingsBooked,
        long totalOptOuts,
        double totalClaudeUsd,
        double totalApolloUsd,
        double totalHubspotUsd,
        double totalSpendUsd,
        Double costPerMeetingUsd,
        Map<String, Long> rejectionReasonsBreakdown,
        Map<String, OfferLineStats> statsByOfferLine
) {
    public record OfferLineStats(
            String displayName,
            long accounts,
            long draftsSent,
            long replies,
            long meetingsBooked
    ) {}
}
