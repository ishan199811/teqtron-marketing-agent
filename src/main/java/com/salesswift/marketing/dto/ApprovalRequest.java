package com.salesswift.marketing.dto;

public record ApprovalRequest(
        String subject,
        String body,
        Integer reviewDurationSeconds,
        Boolean sendImmediately
) {}
