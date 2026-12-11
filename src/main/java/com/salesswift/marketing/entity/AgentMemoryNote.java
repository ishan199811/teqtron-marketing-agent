package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "agent_memory_notes")
public class AgentMemoryNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private OfferLine offerLine; // null for cross-offer learnings

    private String category; // REJECTION_LESSON, WINNING_ANGLE, TONE_FEEDBACK, SCORING_LESSON

    @Column(columnDefinition = "TEXT", nullable = false)
    private String note;

    private Long sourceDecisionId;
    private boolean active = true;
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public OfferLine getOfferLine() { return offerLine; }
    public void setOfferLine(OfferLine offerLine) { this.offerLine = offerLine; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getSourceDecisionId() { return sourceDecisionId; }
    public void setSourceDecisionId(Long sourceDecisionId) { this.sourceDecisionId = sourceDecisionId; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
