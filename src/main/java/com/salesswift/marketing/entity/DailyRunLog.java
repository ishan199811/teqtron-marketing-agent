package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "daily_run_logs")
public class DailyRunLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String runType; // DAILY_PIPELINE, WEEKLY_POSTS, FOLLOWUP_QUEUE, WEEKLY_LEARNING
    private LocalDateTime startedAt = LocalDateTime.now();
    private LocalDateTime completedAt;
    private int accountsScanned;
    private int accountsQualified;
    private int accountsDroppedDnc;
    private int accountsDroppedGeo;
    private int draftsCreated;
    private String status = "RUNNING"; // RUNNING, COMPLETED, FAILED

    @Column(columnDefinition = "TEXT")
    private String summary;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRunType() { return runType; }
    public void setRunType(String runType) { this.runType = runType; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public int getAccountsScanned() { return accountsScanned; }
    public void setAccountsScanned(int accountsScanned) { this.accountsScanned = accountsScanned; }
    public int getAccountsQualified() { return accountsQualified; }
    public void setAccountsQualified(int accountsQualified) { this.accountsQualified = accountsQualified; }
    public int getAccountsDroppedDnc() { return accountsDroppedDnc; }
    public void setAccountsDroppedDnc(int accountsDroppedDnc) { this.accountsDroppedDnc = accountsDroppedDnc; }
    public int getAccountsDroppedGeo() { return accountsDroppedGeo; }
    public void setAccountsDroppedGeo(int accountsDroppedGeo) { this.accountsDroppedGeo = accountsDroppedGeo; }
    public int getDraftsCreated() { return draftsCreated; }
    public void setDraftsCreated(int draftsCreated) { this.draftsCreated = draftsCreated; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
}
