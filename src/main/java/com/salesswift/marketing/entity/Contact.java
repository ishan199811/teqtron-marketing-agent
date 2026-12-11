package com.salesswift.marketing.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "contacts")
public class Contact {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    private String firstName;
    private String lastName;

    @Column(unique = true, nullable = false)
    private String email;

    private String roleTitle;
    private String linkedinUrl;
    private String source = "Apollo";
    private String country = "US";
    private boolean optedOut = false;
    private LocalDateTime optedOutAt;

    @Column(unique = true, nullable = false)
    private String unsubscribeToken = UUID.randomUUID().toString();

    private String hubspotContactId;
    private LocalDateTime createdAt = LocalDateTime.now();

    public String getFullName() {
        String f = firstName == null ? "" : firstName.trim();
        String l = lastName == null ? "" : lastName.trim();
        return (f + " " + l).trim();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Account getAccount() { return account; }
    public void setAccount(Account account) { this.account = account; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getRoleTitle() { return roleTitle; }
    public void setRoleTitle(String roleTitle) { this.roleTitle = roleTitle; }
    public String getLinkedinUrl() { return linkedinUrl; }
    public void setLinkedinUrl(String linkedinUrl) { this.linkedinUrl = linkedinUrl; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public boolean isOptedOut() { return optedOut; }
    public void setOptedOut(boolean optedOut) { this.optedOut = optedOut; }
    public LocalDateTime getOptedOutAt() { return optedOutAt; }
    public void setOptedOutAt(LocalDateTime optedOutAt) { this.optedOutAt = optedOutAt; }
    public String getUnsubscribeToken() { return unsubscribeToken; }
    public void setUnsubscribeToken(String unsubscribeToken) { this.unsubscribeToken = unsubscribeToken; }
    public String getHubspotContactId() { return hubspotContactId; }
    public void setHubspotContactId(String hubspotContactId) { this.hubspotContactId = hubspotContactId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
