package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "api_cost_logs")
public class ApiCostLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String provider; // CLAUDE, APOLLO, HUBSPOT
    private String modelOrEndpoint;
    private long inputTokens;
    private long outputTokens;
    private int creditsUsed;
    private double estimatedUsd;
    private Long accountId;
    private LocalDateTime loggedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getModelOrEndpoint() { return modelOrEndpoint; }
    public void setModelOrEndpoint(String modelOrEndpoint) { this.modelOrEndpoint = modelOrEndpoint; }
    public long getInputTokens() { return inputTokens; }
    public void setInputTokens(long inputTokens) { this.inputTokens = inputTokens; }
    public long getOutputTokens() { return outputTokens; }
    public void setOutputTokens(long outputTokens) { this.outputTokens = outputTokens; }
    public int getCreditsUsed() { return creditsUsed; }
    public void setCreditsUsed(int creditsUsed) { this.creditsUsed = creditsUsed; }
    public double getEstimatedUsd() { return estimatedUsd; }
    public void setEstimatedUsd(double estimatedUsd) { this.estimatedUsd = estimatedUsd; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public LocalDateTime getLoggedAt() { return loggedAt; }
    public void setLoggedAt(LocalDateTime loggedAt) { this.loggedAt = loggedAt; }
}
