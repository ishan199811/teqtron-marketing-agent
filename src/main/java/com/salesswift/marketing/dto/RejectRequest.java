package com.salesswift.marketing.dto;

import com.salesswift.marketing.entity.RejectionReason;

public record RejectRequest(
        RejectionReason reason,
        String note,
        Integer reviewDurationSeconds
) {}
