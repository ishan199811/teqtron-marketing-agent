package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "sending_inboxes")
public class SendingInbox {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String emailAddress;

    private String displayName;
    private String sendingDomain;
    private int dailyCap = 25;
    private boolean spfVerified = false;
    private boolean dkimVerified = false;
    private boolean dmarcVerified = false;
    private boolean warmed = false;
    private boolean active = true;
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEmailAddress() { return emailAddress; }
    public void setEmailAddress(String emailAddress) { this.emailAddress = emailAddress; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getSendingDomain() { return sendingDomain; }
    public void setSendingDomain(String sendingDomain) { this.sendingDomain = sendingDomain; }
    public int getDailyCap() { return dailyCap; }
    public void setDailyCap(int dailyCap) { this.dailyCap = dailyCap; }
    public boolean isSpfVerified() { return spfVerified; }
    public void setSpfVerified(boolean spfVerified) { this.spfVerified = spfVerified; }
    public boolean isDkimVerified() { return dkimVerified; }
    public void setDkimVerified(boolean dkimVerified) { this.dkimVerified = dkimVerified; }
    public boolean isDmarcVerified() { return dmarcVerified; }
    public void setDmarcVerified(boolean dmarcVerified) { this.dmarcVerified = dmarcVerified; }
    public boolean isWarmed() { return warmed; }
    public void setWarmed(boolean warmed) { this.warmed = warmed; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
