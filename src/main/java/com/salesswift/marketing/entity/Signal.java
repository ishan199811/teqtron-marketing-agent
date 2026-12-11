package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "signals")
public class Signal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Enumerated(EnumType.STRING)
    private OfferLine offerLine;

    @Column(nullable = false)
    private String triggerType;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String summary;

    @Column(length = 1000)
    private String sourceLink;

    private LocalDate dateFound = LocalDate.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Account getAccount() { return account; }
    public void setAccount(Account account) { this.account = account; }
    public OfferLine getOfferLine() { return offerLine; }
    public void setOfferLine(OfferLine offerLine) { this.offerLine = offerLine; }
    public String getTriggerType() { return triggerType; }
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getSourceLink() { return sourceLink; }
    public void setSourceLink(String sourceLink) { this.sourceLink = sourceLink; }
    public LocalDate getDateFound() { return dateFound; }
    public void setDateFound(LocalDate dateFound) { this.dateFound = dateFound; }
}
