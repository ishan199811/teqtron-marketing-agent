package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String companyName;

    @Column(unique = true)
    private String domain;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferLine offerLine;

    private int fitScore;
    private int intentScore;
    private int timingScore;
    private int icpScore;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status = AccountStatus.SCANNED;

    private String owner;
    private String country;
    private String industry;
    private String hubspotCompanyId;

    @Column(columnDefinition = "TEXT")
    private String scoreRationale;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCompanyName() { return companyName; }
    public void setCompanyName(String companyName) { this.companyName = companyName; }
    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }
    public OfferLine getOfferLine() { return offerLine; }
    public void setOfferLine(OfferLine offerLine) { this.offerLine = offerLine; }
    public int getFitScore() { return fitScore; }
    public void setFitScore(int fitScore) { this.fitScore = fitScore; }
    public int getIntentScore() { return intentScore; }
    public void setIntentScore(int intentScore) { this.intentScore = intentScore; }
    public int getTimingScore() { return timingScore; }
    public void setTimingScore(int timingScore) { this.timingScore = timingScore; }
    public int getIcpScore() { return icpScore; }
    public void setIcpScore(int icpScore) { this.icpScore = icpScore; }
    public AccountStatus getStatus() { return status; }
    public void setStatus(AccountStatus status) { this.status = status; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getIndustry() { return industry; }
    public void setIndustry(String industry) { this.industry = industry; }
    public String getHubspotCompanyId() { return hubspotCompanyId; }
    public void setHubspotCompanyId(String hubspotCompanyId) { this.hubspotCompanyId = hubspotCompanyId; }
    public String getScoreRationale() { return scoreRationale; }
    public void setScoreRationale(String scoreRationale) { this.scoreRationale = scoreRationale; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
