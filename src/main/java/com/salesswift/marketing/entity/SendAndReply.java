package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "sends_and_replies")
public class SendAndReply {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long draftId;
    private Long contactId;
    private Long accountId;

    @Enumerated(EnumType.STRING)
    private OfferLine offerLine;

    private String recipientEmail;
    private String sendingInboxEmail;
    private String gmailMessageId;
    private String gmailThreadId;
    private LocalDateTime sentAt = LocalDateTime.now();

    private boolean replied = false;
    private LocalDateTime repliedAt;

    @Column(columnDefinition = "TEXT")
    private String replySnippet;

    private boolean bounced = false;
    private String bounceReason;

    private boolean optedOut = false;
    private boolean meetingBooked = false;
    private String hubspotEngagementId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDraftId() { return draftId; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }
    public Long getContactId() { return contactId; }
    public void setContactId(Long contactId) { this.contactId = contactId; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public OfferLine getOfferLine() { return offerLine; }
    public void setOfferLine(OfferLine offerLine) { this.offerLine = offerLine; }
    public String getRecipientEmail() { return recipientEmail; }
    public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }
    public String getSendingInboxEmail() { return sendingInboxEmail; }
    public void setSendingInboxEmail(String sendingInboxEmail) { this.sendingInboxEmail = sendingInboxEmail; }
    public String getGmailMessageId() { return gmailMessageId; }
    public void setGmailMessageId(String gmailMessageId) { this.gmailMessageId = gmailMessageId; }
    public String getGmailThreadId() { return gmailThreadId; }
    public void setGmailThreadId(String gmailThreadId) { this.gmailThreadId = gmailThreadId; }
    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }
    public boolean isReplied() { return replied; }
    public void setReplied(boolean replied) { this.replied = replied; }
    public LocalDateTime getRepliedAt() { return repliedAt; }
    public void setRepliedAt(LocalDateTime repliedAt) { this.repliedAt = repliedAt; }
    public String getReplySnippet() { return replySnippet; }
    public void setReplySnippet(String replySnippet) { this.replySnippet = replySnippet; }
    public boolean isBounced() { return bounced; }
    public void setBounced(boolean bounced) { this.bounced = bounced; }
    public String getBounceReason() { return bounceReason; }
    public void setBounceReason(String bounceReason) { this.bounceReason = bounceReason; }
    public boolean isOptedOut() { return optedOut; }
    public void setOptedOut(boolean optedOut) { this.optedOut = optedOut; }
    public boolean isMeetingBooked() { return meetingBooked; }
    public void setMeetingBooked(boolean meetingBooked) { this.meetingBooked = meetingBooked; }
    public String getHubspotEngagementId() { return hubspotEngagementId; }
    public void setHubspotEngagementId(String hubspotEngagementId) { this.hubspotEngagementId = hubspotEngagementId; }
}
