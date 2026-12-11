package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "offer_line_icps")
public class OfferLineIcp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(unique = true, nullable = false)
    private OfferLine offerLine;

    private String displayName;

    @Column(columnDefinition = "TEXT")
    private String buyerPersonas;

    @Column(columnDefinition = "TEXT")
    private String targetSignals;

    @Column(columnDefinition = "TEXT")
    private String approvedProofSummary;

    @Column(columnDefinition = "TEXT")
    private String searchKeywords;

    private int weeklyAccountTarget = 12;
    private boolean pilotEnabled = true;
    private String primaryReviewer;
    private String backupReviewer;
    private boolean signedOffByLead = false;
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void onUpdate() { this.updatedAt = LocalDateTime.now(); }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public OfferLine getOfferLine() { return offerLine; }
    public void setOfferLine(OfferLine offerLine) { this.offerLine = offerLine; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getBuyerPersonas() { return buyerPersonas; }
    public void setBuyerPersonas(String buyerPersonas) { this.buyerPersonas = buyerPersonas; }
    public String getTargetSignals() { return targetSignals; }
    public void setTargetSignals(String targetSignals) { this.targetSignals = targetSignals; }
    public String getApprovedProofSummary() { return approvedProofSummary; }
    public void setApprovedProofSummary(String approvedProofSummary) { this.approvedProofSummary = approvedProofSummary; }
    public String getSearchKeywords() { return searchKeywords; }
    public void setSearchKeywords(String searchKeywords) { this.searchKeywords = searchKeywords; }
    public int getWeeklyAccountTarget() { return weeklyAccountTarget; }
    public void setWeeklyAccountTarget(int weeklyAccountTarget) { this.weeklyAccountTarget = weeklyAccountTarget; }
    public boolean isPilotEnabled() { return pilotEnabled; }
    public void setPilotEnabled(boolean pilotEnabled) { this.pilotEnabled = pilotEnabled; }
    public String getPrimaryReviewer() { return primaryReviewer; }
    public void setPrimaryReviewer(String primaryReviewer) { this.primaryReviewer = primaryReviewer; }
    public String getBackupReviewer() { return backupReviewer; }
    public void setBackupReviewer(String backupReviewer) { this.backupReviewer = backupReviewer; }
    public boolean isSignedOffByLead() { return signedOffByLead; }
    public void setSignedOffByLead(boolean signedOffByLead) { this.signedOffByLead = signedOffByLead; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
