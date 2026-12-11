package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "decisions")
public class DecisionLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long draftId;
    private Long accountId;

    @Enumerated(EnumType.STRING)
    private OfferLine offerLine;

    @Column(nullable = false)
    private String action; // APPROVED, EDITED_AND_APPROVED, REJECTED, COPIED_LINKEDIN, PUBLISHED_POST

    @Enumerated(EnumType.STRING)
    private EditSeverity editSeverity = EditSeverity.NONE;

    private double editChangeRatio;

    @Column(nullable = false)
    private String reviewerName;

    @Enumerated(EnumType.STRING)
    private RejectionReason rejectionReason;

    @Column(columnDefinition = "TEXT")
    private String rejectionNote;

    private Integer reviewDurationSeconds;
    private boolean syncedToHubspot = false;
    private LocalDateTime decidedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDraftId() { return draftId; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public OfferLine getOfferLine() { return offerLine; }
    public void setOfferLine(OfferLine offerLine) { this.offerLine = offerLine; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public EditSeverity getEditSeverity() { return editSeverity; }
    public void setEditSeverity(EditSeverity editSeverity) { this.editSeverity = editSeverity; }
    public double getEditChangeRatio() { return editChangeRatio; }
    public void setEditChangeRatio(double editChangeRatio) { this.editChangeRatio = editChangeRatio; }
    public String getReviewerName() { return reviewerName; }
    public void setReviewerName(String reviewerName) { this.reviewerName = reviewerName; }
    public RejectionReason getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(RejectionReason rejectionReason) { this.rejectionReason = rejectionReason; }
    public String getRejectionNote() { return rejectionNote; }
    public void setRejectionNote(String rejectionNote) { this.rejectionNote = rejectionNote; }
    public Integer getReviewDurationSeconds() { return reviewDurationSeconds; }
    public void setReviewDurationSeconds(Integer reviewDurationSeconds) { this.reviewDurationSeconds = reviewDurationSeconds; }
    public boolean isSyncedToHubspot() { return syncedToHubspot; }
    public void setSyncedToHubspot(boolean syncedToHubspot) { this.syncedToHubspot = syncedToHubspot; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(LocalDateTime decidedAt) { this.decidedAt = decidedAt; }
}
