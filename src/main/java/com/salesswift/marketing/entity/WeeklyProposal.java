package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "weekly_proposals")
public class WeeklyProposal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String weekLabel;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(columnDefinition = "TEXT")
    private String proposedScoringChanges;

    @Column(columnDefinition = "TEXT")
    private String proposedPromptChanges;

    private String status = "PENDING"; // PENDING, ACCEPTED, DISMISSED
    private String reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getWeekLabel() { return weekLabel; }
    public void setWeekLabel(String weekLabel) { this.weekLabel = weekLabel; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getProposedScoringChanges() { return proposedScoringChanges; }
    public void setProposedScoringChanges(String proposedScoringChanges) { this.proposedScoringChanges = proposedScoringChanges; }
    public String getProposedPromptChanges() { return proposedPromptChanges; }
    public void setProposedPromptChanges(String proposedPromptChanges) { this.proposedPromptChanges = proposedPromptChanges; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
