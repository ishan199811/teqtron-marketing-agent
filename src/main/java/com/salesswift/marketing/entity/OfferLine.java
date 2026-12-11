package com.salesswift.marketing.entity;

public enum OfferLine {
    EDI_SAP_ORDER_AUTOMATION("EDI and SAP order automation"),
    PLM_SERVICES("PLM services"),
    INTEGRATION_MIDDLEWARE("Integration and middleware"),
    AGENTIC_AI_PLM_ERP("Agentic AI for PLM and ERP");

    private final String displayName;

    OfferLine(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
