package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.salesswift.marketing.entity.Account;
import com.salesswift.marketing.entity.ApiCostLog;
import com.salesswift.marketing.entity.Contact;
import com.salesswift.marketing.entity.DecisionLog;
import com.salesswift.marketing.entity.OutreachDraft;
import com.salesswift.marketing.entity.SendAndReply;
import com.salesswift.marketing.repository.ApiCostLogRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * HubSpot System-of-Record integration (Section 5 & Section 9):
 * Every account, contact, draft decision, send, reply, bounce, opt-out, and meeting is synced here.
 * Also checked BEFORE research starts to exclude existing contacts, active deals/customers, and opt-outs.
 */
@Service
public class HubSpotSyncService {

    private static final Logger log = LoggerFactory.getLogger(HubSpotSyncService.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ApiCostLogRepository costLogRepo;
    private final boolean configured;

    public record HubSpotRestrictionCheck(boolean blocked, String reason) {}

    public HubSpotSyncService(
            RestClient.Builder builder,
            ApiCostLogRepository costLogRepo,
            @Value("${hubspot.base-url:https://api.hubapi.com}") String baseUrl,
            @Value("${hubspot.service-key:}") String serviceKey) {
        this.costLogRepo = costLogRepo;
        this.configured = serviceKey != null && !serviceKey.isBlank();
        this.restClient = builder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + (serviceKey != null ? serviceKey : ""))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    public boolean isConfigured() {
        return configured;
    }

    /**
     * Checks HubSpot before prospecting/research for:
     * 1. Existing contact or opt-out (`hs_email_optout=true`)
     * 2. Existing company with customer lifecycle or open deals
     */
    public HubSpotRestrictionCheck checkExistingOrRestricted(String domain, String email) {
        if (!configured) {
            return new HubSpotRestrictionCheck(false, null);
        }
        try {
            if (email != null && !email.isBlank()) {
                Map<String, Object> body = Map.of(
                        "filterGroups", List.of(Map.of("filters", List.of(
                                Map.of("propertyName", "email", "operator", "EQ", "value", email.trim().toLowerCase())
                        ))),
                        "properties", List.of("email", "lifecyclestage", "hs_email_optout"),
                        "limit", 1
                );
                String raw = restClient.post()
                        .uri("/crm/v3/objects/contacts/search")
                        .body(body)
                        .retrieve()
                        .body(String.class);
                JsonNode results = objectMapper.readTree(raw).path("results");
                if (results.isArray() && !results.isEmpty()) {
                    JsonNode props = results.get(0).path("properties");
                    if ("true".equalsIgnoreCase(props.path("hs_email_optout").asText(""))) {
                        return new HubSpotRestrictionCheck(true, "Contact opted out in HubSpot");
                    }
                    return new HubSpotRestrictionCheck(true, "Contact already exists in HubSpot (dedup)");
                }
            }

            if (domain != null && !domain.isBlank()) {
                Map<String, Object> body = Map.of(
                        "filterGroups", List.of(Map.of("filters", List.of(
                                Map.of("propertyName", "domain", "operator", "EQ", "value", domain.trim().toLowerCase())
                        ))),
                        "properties", List.of("name", "domain", "lifecyclestage", "num_associated_deals"),
                        "limit", 1
                );
                String raw = restClient.post()
                        .uri("/crm/v3/objects/companies/search")
                        .body(body)
                        .retrieve()
                        .body(String.class);
                JsonNode results = objectMapper.readTree(raw).path("results");
                if (results.isArray() && !results.isEmpty()) {
                    JsonNode props = results.get(0).path("properties");
                    String stage = props.path("lifecyclestage").asText("");
                    int deals = props.path("num_associated_deals").asInt(0);
                    if ("customer".equalsIgnoreCase(stage) || deals > 0) {
                        return new HubSpotRestrictionCheck(true,
                                "Current customer or active deal in HubSpot (stage=" + stage + ", deals=" + deals + ")");
                    }
                    return new HubSpotRestrictionCheck(true, "Company already exists in HubSpot (dedup)");
                }
            }
        } catch (Exception ex) {
            log.warn("HubSpot pre-check failed (continuing safely with local DNC): {}", ex.getMessage());
        }
        return new HubSpotRestrictionCheck(false, null);
    }

    public String upsertCompany(Account account) {
        if (!configured || account == null) return account != null ? account.getHubspotCompanyId() : null;
        try {
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("name", account.getCompanyName());
            if (account.getDomain() != null) props.put("domain", account.getDomain());
            if (account.getIndustry() != null) props.put("industry", account.getIndustry());
            if (account.getCountry() != null) props.put("country", account.getCountry());
            props.put("description", "Teqtron Offer Line: " + account.getOfferLine().getDisplayName()
                    + " | ICP Score: " + account.getIcpScore()
                    + " | Status: " + account.getStatus().name());

            String raw;
            if (account.getHubspotCompanyId() != null && !account.getHubspotCompanyId().isBlank()) {
                raw = restClient.patch()
                        .uri("/crm/v3/objects/companies/{id}", account.getHubspotCompanyId())
                        .body(Map.of("properties", props))
                        .retrieve()
                        .body(String.class);
            } else {
                raw = restClient.post()
                        .uri("/crm/v3/objects/companies")
                        .body(Map.of("properties", props))
                        .retrieve()
                        .body(String.class);
            }
            String id = objectMapper.readTree(raw).path("id").asText(account.getHubspotCompanyId());
            logHubSpotCall("/crm/v3/objects/companies", account.getId());
            return id;
        } catch (Exception ex) {
            log.warn("HubSpot company sync skipped for {}: {}", account.getCompanyName(), ex.getMessage());
            return account.getHubspotCompanyId();
        }
    }

    public String upsertContact(Contact contact) {
        if (!configured || contact == null) return contact != null ? contact.getHubspotContactId() : null;
        try {
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("email", contact.getEmail());
            if (contact.getFirstName() != null) props.put("firstname", contact.getFirstName());
            if (contact.getLastName() != null) props.put("lastname", contact.getLastName());
            if (contact.getRoleTitle() != null) props.put("jobtitle", contact.getRoleTitle());
            if (contact.getAccount() != null) props.put("company", contact.getAccount().getCompanyName());
            if (contact.getCountry() != null) props.put("country", contact.getCountry());
            props.put("hs_email_optout", String.valueOf(contact.isOptedOut()));

            String raw;
            if (contact.getHubspotContactId() != null && !contact.getHubspotContactId().isBlank()) {
                raw = restClient.patch()
                        .uri("/crm/v3/objects/contacts/{id}", contact.getHubspotContactId())
                        .body(Map.of("properties", props))
                        .retrieve()
                        .body(String.class);
            } else {
                raw = restClient.post()
                        .uri("/crm/v3/objects/contacts")
                        .body(Map.of("properties", props))
                        .retrieve()
                        .body(String.class);
            }
            String id = objectMapper.readTree(raw).path("id").asText(contact.getHubspotContactId());
            logHubSpotCall("/crm/v3/objects/contacts", contact.getAccount() != null ? contact.getAccount().getId() : null);
            return id;
        } catch (Exception ex) {
            log.warn("HubSpot contact sync skipped for {}: {}", contact.getEmail(), ex.getMessage());
            return contact.getHubspotContactId();
        }
    }

    public boolean logDecisionNote(OutreachDraft draft, DecisionLog decision) {
        if (!configured) return false;
        try {
            String noteBody = String.format(
                    "[Teqtron Marketing Agent] Decision: %s | Reviewer: %s | Offer: %s | Channel: %s | Edit: %s | Reason: %s | Note: %s",
                    decision.getAction(),
                    decision.getReviewerName(),
                    draft.getOfferLine().getDisplayName(),
                    draft.getChannel().name(),
                    decision.getEditSeverity(),
                    decision.getRejectionReason() != null ? decision.getRejectionReason().name() : "N/A",
                    decision.getRejectionNote() != null ? decision.getRejectionNote() : "");

            Map<String, Object> props = Map.of(
                    "hs_timestamp", String.valueOf(Instant.now().toEpochMilli()),
                    "hs_note_body", noteBody
            );
            restClient.post()
                    .uri("/crm/v3/objects/notes")
                    .body(Map.of("properties", props))
                    .retrieve()
                    .body(String.class);
            logHubSpotCall("/crm/v3/objects/notes", draft.getAccount() != null ? draft.getAccount().getId() : null);
            return true;
        } catch (Exception ex) {
            log.warn("HubSpot decision log failed for draft {}: {}", draft.getId(), ex.getMessage());
            return false;
        }
    }

    public String logSendOrReplyNote(SendAndReply record, String eventLabel) {
        if (!configured) return null;
        try {
            String noteBody = String.format(
                    "[Teqtron Marketing Agent] %s | To: %s | Inbox: %s | Replied: %s | Bounced: %s | OptedOut: %s | Meeting: %s",
                    eventLabel,
                    record.getRecipientEmail(),
                    record.getSendingInboxEmail(),
                    record.isReplied(),
                    record.isBounced(),
                    record.isOptedOut(),
                    record.isMeetingBooked());
            Map<String, Object> props = Map.of(
                    "hs_timestamp", String.valueOf(Instant.now().toEpochMilli()),
                    "hs_note_body", noteBody
            );
            String raw = restClient.post()
                    .uri("/crm/v3/objects/notes")
                    .body(Map.of("properties", props))
                    .retrieve()
                    .body(String.class);
            logHubSpotCall("/crm/v3/objects/notes", record.getAccountId());
            return objectMapper.readTree(raw).path("id").asText(null);
        } catch (Exception ex) {
            log.warn("HubSpot send/reply log failed: {}", ex.getMessage());
            return null;
        }
    }

    public void markContactOptedOut(Contact contact) {
        if (!configured || contact == null) return;
        contact.setOptedOut(true);
        upsertContact(contact);
    }

    private void logHubSpotCall(String endpoint, Long accountId) {
        ApiCostLog entry = new ApiCostLog();
        entry.setProvider("HUBSPOT");
        entry.setModelOrEndpoint(endpoint);
        entry.setCreditsUsed(1);
        entry.setEstimatedUsd(0.0); // Free tier in pilot
        entry.setAccountId(accountId);
        costLogRepo.save(entry);
    }
}
