package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "outreach_drafts")
public class OutreachDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id")
    private Account account;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "brief_id")
    private AccountBrief brief;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "contact_id")
    private Contact contact;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferLine offerLine;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DraftChannel channel;

    private String sequenceGroupId;
    private String targetPersonaOrAuthor; // For LinkedIn posts (e.g., "Teqtron Company Page" or named leader)

    private String subject;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String body;

    private String originalSubject;

    @Column(columnDefinition = "TEXT")
    private String originalBody;

    private int version = 1;

    @Column(columnDefinition = "TEXT")
    private String triggerCitation;

    @Column(length = 1000)
    private String triggerSourceLink;

    @Column(columnDefinition = "TEXT")
    private String claimsFlagged; // JSON array or newline-separated list of unverified claims

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DraftStatus status = DraftStatus.PENDING_REVIEW;

    private LocalDate scheduledForDate;
    private String approvedBy;
    private LocalDateTime approvedAt;
    private LocalDateTime sentAt;
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Account getAccount() {
        return account;
    }

    public void setAccount(Account account) {
        this.account = account;
    }

    public AccountBrief getBrief() {
        return brief;
    }

    public void setBrief(AccountBrief brief) {
        this.brief = brief;
    }

    public Contact getContact() {
        return contact;
    }

    public void setContact(Contact contact) {
        this.contact = contact;
    }

    public OfferLine getOfferLine() {
        return offerLine;
    }

    public void setOfferLine(OfferLine offerLine) {
        this.offerLine = offerLine;
    }

    public DraftChannel getChannel() {
        return channel;
    }

    public void setChannel(DraftChannel channel) {
        this.channel = channel;
    }

    public String getSequenceGroupId() {
        return sequenceGroupId;
    }

    public void setSequenceGroupId(String sequenceGroupId) {
        this.sequenceGroupId = sequenceGroupId;
    }

    public String getTargetPersonaOrAuthor() {
        return targetPersonaOrAuthor;
    }

    public void setTargetPersonaOrAuthor(String targetPersonaOrAuthor) {
        this.targetPersonaOrAuthor = targetPersonaOrAuthor;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public String getOriginalSubject() {
        return originalSubject;
    }

    public void setOriginalSubject(String originalSubject) {
        this.originalSubject = originalSubject;
    }

    public String getOriginalBody() {
        return originalBody;
    }

    public void setOriginalBody(String originalBody) {
        this.originalBody = originalBody;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public String getTriggerCitation() {
        return triggerCitation;
    }

    public void setTriggerCitation(String triggerCitation) {
        this.triggerCitation = triggerCitation;
    }

    public String getTriggerSourceLink() {
        return triggerSourceLink;
    }

    public void setTriggerSourceLink(String triggerSourceLink) {
        this.triggerSourceLink = triggerSourceLink;
    }

    public String getClaimsFlagged() {
        return claimsFlagged;
    }

    public void setClaimsFlagged(String claimsFlagged) {
        this.claimsFlagged = claimsFlagged;
    }

    public DraftStatus getStatus() {
        return status;
    }

    public void setStatus(DraftStatus status) {
        this.status = status;
    }

    public LocalDate getScheduledForDate() {
        return scheduledForDate;
    }

    public void setScheduledForDate(LocalDate scheduledForDate) {
        this.scheduledForDate = scheduledForDate;
    }

    public String getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(String approvedBy) {
        this.approvedBy = approvedBy;
    }

    public LocalDateTime getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(LocalDateTime approvedAt) {
        this.approvedAt = approvedAt;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }

    public void setSentAt(LocalDateTime sentAt) {
        this.sentAt = sentAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
