package com.salesswift.marketing.dto;

public record EngagementEventRequest(
        Boolean replied,
        String replySnippet,
        Boolean bounced,
        String bounceReason,
        Boolean optedOut,
        Boolean meetingBooked
) {}
