package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "briefs")
public class AccountBrief {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferLine chosenOfferLine;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String whyNow;

    @Column(length = 1000)
    private String triggerSourceLink;

    @Column(columnDefinition = "TEXT")
    private String likelyPain;

    @Column(columnDefinition = "TEXT")
    private String researchSummary;

    @Column(columnDefinition = "TEXT")
    private String citedProofPoints;

    @Column(columnDefinition = "TEXT")
    private String recommendedContactsSummary;

    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Account getAccount() { return account; }
    public void setAccount(Account account) { this.account = account; }
    public OfferLine getChosenOfferLine() { return chosenOfferLine; }
    public void setChosenOfferLine(OfferLine chosenOfferLine) { this.chosenOfferLine = chosenOfferLine; }
    public String getWhyNow() { return whyNow; }
    public void setWhyNow(String whyNow) { this.whyNow = whyNow; }
    public String getTriggerSourceLink() { return triggerSourceLink; }
    public void setTriggerSourceLink(String triggerSourceLink) { this.triggerSourceLink = triggerSourceLink; }
    public String getLikelyPain() { return likelyPain; }
    public void setLikelyPain(String likelyPain) { this.likelyPain = likelyPain; }
    public String getResearchSummary() { return researchSummary; }
    public void setResearchSummary(String researchSummary) { this.researchSummary = researchSummary; }
    public String getCitedProofPoints() { return citedProofPoints; }
    public void setCitedProofPoints(String citedProofPoints) { this.citedProofPoints = citedProofPoints; }
    public String getRecommendedContactsSummary() { return recommendedContactsSummary; }
    public void setRecommendedContactsSummary(String recommendedContactsSummary) { this.recommendedContactsSummary = recommendedContactsSummary; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
