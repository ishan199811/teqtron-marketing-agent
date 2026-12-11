package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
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
import org.springframework.web.client.RestClientResponseException;

@Service
public class LeadService {

    private static final Logger log = LoggerFactory.getLogger(LeadService.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public record LeadSearchRequest(
            List<String> personTitles,
            List<String> personLocations,
            String qKeywords,
            Integer page,
            Integer perPage
    ) {}

    public record LeadEnrichRequest(
            String id,
            String name,
            String firstName,
            String lastName,
            String organizationName,
            String domain,
            String linkedinUrl,
            String email,
            Boolean revealPersonalEmails,
            Boolean revealPhoneNumber,
            Boolean pollOnly,
            String webhookUrl
    ) {}

    public record BulkLeadEnrichRequest(
            List<LeadEnrichRequest> details,
            Boolean revealPersonalEmails,
            Boolean revealPhoneNumber,
            Boolean pollOnly,
            String webhookUrl
    ) {}

    public LeadService(
            @Value("${apollo.base-url:https://api.apollo.io}") String baseUrl,
            @Value("${apollo.api-key:}") String apiKey) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("x-api-key", apiKey != null ? apiKey : "")
                .build();
        this.objectMapper = new ObjectMapper();
    }

    public String checkHealth() {
        try {
            return restClient.get()
                    .uri("/api/v1/auth/health")
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo health check failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String searchLeads(LeadSearchRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (request != null) {
            if (request.personTitles() != null && !request.personTitles().isEmpty()) {
                body.put("person_titles", request.personTitles());
            }
            if (request.personLocations() != null && !request.personLocations().isEmpty()) {
                body.put("person_locations", request.personLocations());
            }
            if (request.qKeywords() != null && !request.qKeywords().isBlank()) {
                body.put("q_keywords", request.qKeywords().trim());
            }
            body.put("page", request.page() != null ? request.page() : 1);
            body.put("per_page", request.perPage() != null ? request.perPage() : 25);
        } else {
            body.put("page", 1);
            body.put("per_page", 25);
        }

        try {
            return restClient.post()
                    .uri("/api/v1/mixed_people/api_search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo search failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String enrichLeadSummary(LeadEnrichRequest request) {
        String rawResponse = callPeopleMatch(request);
        return extractLeadSummary(rawResponse);
    }

    public String enrichLeadRaw(LeadEnrichRequest request) {
        return callPeopleMatch(request);
    }

    public String enrichLeadComplete(LeadEnrichRequest request, int maxPolls, long pollIntervalMs) {
        String rawResponse = callPeopleMatch(request);

        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            JsonNode person = root.path("person");
            JsonNode org = person.path("organization");

            ObjectNode out = objectMapper.createObjectNode();
            out.put("name", person.path("name").asText(""));
            out.put("title", person.path("title").asText(""));
            out.put("headline", person.path("headline").asText(""));
            out.put("email", person.path("email").asText(""));
            out.put("personLinkedinUrl", person.path("linkedin_url").asText(""));
            out.put("companyLinkedinUrl", org.path("linkedin_url").asText(""));
            out.put("website", org.path("website_url").asText(org.path("primary_domain").asText("")));

            ObjectNode placeAndAddress = objectMapper.createObjectNode();
            placeAndAddress.put("city", person.path("city").asText(""));
            placeAndAddress.put("state", person.path("state").asText(""));
            placeAndAddress.put("country", person.path("country").asText(""));
            placeAndAddress.put("postalCode", person.path("postal_code").asText(""));
            placeAndAddress.put("formattedAddress", person.path("formatted_address").asText(""));
            placeAndAddress.put("streetAddress", person.path("street_address").asText(""));
            placeAndAddress.put("companyName", org.path("name").asText(""));
            placeAndAddress.put("companyAddress", org.path("raw_address").asText(""));
            out.set("placeAndAddress", placeAndAddress);

            ObjectNode interestedIn = objectMapper.createObjectNode();
            interestedIn.put("roleTitle", person.path("title").asText(""));
            interestedIn.put("headline", person.path("headline").asText(""));
            interestedIn.put("industry", org.path("industry").asText(""));
            interestedIn.set("keywords", org.path("keywords").isArray()
                    ? org.path("keywords").deepCopy()
                    : objectMapper.createArrayNode());
            out.set("interestedIn", interestedIn);

            ArrayNode phones = objectMapper.createArrayNode();
            String hqPhone = org.path("phone").asText("");
            if (!hqPhone.isBlank()) {
                ObjectNode hq = objectMapper.createObjectNode();
                hq.put("type", "company_hq");
                hq.put("number", hqPhone);
                phones.add(hq);
            }

            String requestIdStr = root.path("request_id_str").asText("");
            String phoneStatus = root.path("phone_enrichment").path("status").asText("");
            out.put("phoneEnrichmentStatus", phoneStatus);
            out.put("requestId", requestIdStr);

            if ("pending".equalsIgnoreCase(phoneStatus) && !requestIdStr.isBlank()) {
                JsonNode polledPhones = pollPhoneNumbers(requestIdStr, maxPolls, pollIntervalMs);
                if (polledPhones != null && polledPhones.isArray()) {
                    for (JsonNode p : polledPhones) {
                        ObjectNode item = objectMapper.createObjectNode();
                        item.put("type", p.path("type_cd").asText(p.path("type").asText("direct")));
                        item.put("number", p.path("sanitized_number").asText(p.path("raw_number").asText("")));
                        item.put("status", p.path("status_cd").asText(""));
                        phones.add(item);
                    }
                }
            }

            out.set("phoneNumbers", phones);
            return objectMapper.writeValueAsString(out);
        } catch (RestClientResponseException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to build complete lead response", ex);
            throw new IllegalStateException("Failed to process complete enrichment response", ex);
        }
    }

    public String enrichLeadsBulk(BulkLeadEnrichRequest request) {
        List details = request.details() != null
                ? request.details().stream().map(this::buildPersonIdentifiers).toList()
                : List.of();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("details", details);
        applyRevealOptions(
                body,
                request.revealPersonalEmails(),
                request.revealPhoneNumber(),
                request.pollOnly(),
                request.webhookUrl()
        );

        try {
            return restClient.post()
                    .uri("/api/v1/people/bulk_match")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo bulk enrichment failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String getPhoneEnrichmentResult(String requestId, boolean summary) {
        try {
            String rawResponse = restClient.get()
                    .uri("/api/v1/webhook_result/{requestId}", requestId)
                    .retrieve()
                    .body(String.class);

            return summary ? extractPhonePollSummary(rawResponse) : rawResponse;
        } catch (RestClientResponseException ex) {
            log.info("Apollo webhook_result poll for requestId={} returned {}: {}",
                    requestId, ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String enrichOrganization(String domain) {
        String cleanDomain = sanitizeDomain(domain);
        try {
            return restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/organizations/enrich")
                            .queryParam("domain", cleanDomain)
                            .build())
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo organization lookup failed for domain={} with {}: {}",
                    cleanDomain, ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String searchOrganizations(Map<String, Object> body) {
        try {
            return restClient.post()
                    .uri("/api/v1/mixed_companies/search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body != null ? body : Map.of("page", 1, "per_page", 25))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo organization search failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String enrichOrganizationsBulk(Map<String, Object> body) {
        try {
            return restClient.post()
                    .uri("/api/v1/organizations/bulk_enrich")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo bulk organization enrichment failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String getCompleteOrganization(String organizationId) {
        try {
            return restClient.get()
                    .uri("/api/v1/organizations/{organizationId}", organizationId)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo complete organization lookup failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String getOrganizationJobPostings(String organizationId) {
        try {
            return restClient.get()
                    .uri("/api/v1/organizations/{organizationId}/job_postings", organizationId)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo organization job postings lookup failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String getCompletePerson(String personId) {
        try {
            return restClient.get()
                    .uri("/api/v1/people/{personId}", personId)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo complete person lookup failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    public String recordPhoneWebhook(String payload) {
        log.info("Received Apollo phone webhook payload: {}", payload);
        return "{\"status\":\"received\"}";
    }

    private String callPeopleMatch(LeadEnrichRequest request) {
        Map<String, Object> body = buildSingleEnrichPayload(request);
        try {
            return restClient.post()
                    .uri("/api/v1/people/match")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            log.error("Apollo people match failed with {}: {}",
                    ex.getStatusCode(), ex.getResponseBodyAsString());
            throw ex;
        }
    }

    private String sanitizeDomain(String rawDomain) {
        if (rawDomain == null) {
            return "";
        }
        String trimmed = rawDomain.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        try {
            if (trimmed.contains("://")) {
                URI uri = URI.create(trimmed);
                if (uri.getHost() != null) {
                    trimmed = uri.getHost();
                }
            } else if (trimmed.contains("/")) {
                trimmed = trimmed.substring(0, trimmed.indexOf('/'));
            }
        } catch (IllegalArgumentException ignored) {
            // Fall through to string cleanup
        }
        if (trimmed.startsWith("www.")) {
            trimmed = trimmed.substring(4);
        }
        return trimmed.trim();
    }

    private JsonNode pollPhoneNumbers(String requestId, int maxPolls, long pollIntervalMs) {
        for (int attempt = 1; attempt <= maxPolls; attempt++) {
            try {
                Thread.sleep(pollIntervalMs);
                String pollJson = restClient.get()
                        .uri("/api/v1/webhook_result/{requestId}", requestId)
                        .retrieve()
                        .body(String.class);

                JsonNode pollRoot = objectMapper.readTree(pollJson);
                JsonNode people = pollRoot.path("webhook_result").path("people");
                if (people.isArray() && !people.isEmpty()) {
                    return people.get(0).path("phone_numbers");
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (RestClientResponseException ex) {
                if (ex.getStatusCode().value() == 404) {
                    log.debug("Phone result still pending (attempt {}/{})", attempt, maxPolls);
                } else {
                    log.warn("Phone poll error on attempt {}: {}", attempt, ex.getStatusCode());
                    break;
                }
            } catch (Exception ex) {
                log.warn("Error parsing phone poll response on attempt {}", attempt, ex);
                break;
            }
        }
        return null;
    }

    private Map<String, Object> buildSingleEnrichPayload(LeadEnrichRequest request) {
        Map<String, Object> body = buildPersonIdentifiers(request);
        applyRevealOptions(
                body,
                request.revealPersonalEmails(),
                request.revealPhoneNumber(),
                request.pollOnly(),
                request.webhookUrl()
        );
        return body;
    }

    private Map<String, Object> buildPersonIdentifiers(LeadEnrichRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (request == null) {
            return body;
        }
        if (request.id() != null && !request.id().isBlank()) {
            body.put("id", request.id());
        }
        if (request.name() != null && !request.name().isBlank()) {
            body.put("name", request.name());
        }
        if (request.firstName() != null && !request.firstName().isBlank()) {
            body.put("first_name", request.firstName());
        }
        if (request.lastName() != null && !request.lastName().isBlank()) {
            body.put("last_name", request.lastName());
        }
        if (request.organizationName() != null && !request.organizationName().isBlank()) {
            body.put("organization_name", request.organizationName());
        }
        if (request.domain() != null && !request.domain().isBlank()) {
            body.put("domain", sanitizeDomain(request.domain()));
        }
        if (request.linkedinUrl() != null && !request.linkedinUrl().isBlank()) {
            body.put("linkedin_url", request.linkedinUrl());
        }
        if (request.email() != null && !request.email().isBlank()) {
            body.put("email", request.email());
        }
        return body;
    }

    private void applyRevealOptions(
            Map<String, Object> body,
            Boolean revealPersonalEmails,
            Boolean revealPhoneNumber,
            Boolean pollOnly,
            String webhookUrl) {

        body.put("reveal_personal_emails",
                revealPersonalEmails != null ? revealPersonalEmails : true);

        boolean revealPhone = Boolean.TRUE.equals(revealPhoneNumber);
        body.put("reveal_phone_number", revealPhone);

        if (revealPhone) {
            boolean hasWebhook = webhookUrl != null && !webhookUrl.isBlank();
            boolean usePollOnly = Boolean.TRUE.equals(pollOnly) || !hasWebhook;

            if (usePollOnly) {
                body.put("poll_only", true);
            } else {
                body.put("webhook_url", webhookUrl);
            }
        }
    }

    private String extractLeadSummary(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode person = root.path("person");
            JsonNode org = person.path("organization");

            ObjectNode result = objectMapper.createObjectNode();
            result.put("name", person.path("name").asText(""));
            result.put("title", person.path("title").asText(""));
            result.put("email", person.path("email").asText(""));
            result.put("companyName", org.path("name").asText(""));

            String requestIdStr = root.path("request_id_str").asText("");
            if (!requestIdStr.isBlank()) {
                result.put("requestId", requestIdStr);
            }
            String phoneStatus = root.path("phone_enrichment").path("status").asText("");
            if (!phoneStatus.isBlank()) {
                result.put("phoneEnrichmentStatus", phoneStatus);
            }

            ArrayNode phones = objectMapper.createArrayNode();
            JsonNode phoneNumbers = person.path("phone_numbers");
            if (phoneNumbers.isArray()) {
                for (JsonNode phone : phoneNumbers) {
                    ObjectNode phoneItem = objectMapper.createObjectNode();
                    phoneItem.put("type", phone.path("type_cd").asText(phone.path("type").asText("")));
                    phoneItem.put("number", phone.path("sanitized_number").asText(
                            phone.path("raw_number").asText("")));
                    phones.add(phoneItem);
                }
            }
            result.set("phoneNumbers", phones);
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("Could not parse Apollo enrichment JSON, returning raw payload", ex);
            return rawJson;
        }
    }

    private String extractPhonePollSummary(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            ObjectNode result = objectMapper.createObjectNode();
            result.put("requestId", root.path("request_id").asText(""));
            result.put("requestType", root.path("request_type").asText(""));

            ArrayNode peopleOut = objectMapper.createArrayNode();
            JsonNode people = root.path("webhook_result").path("people");
            if (people.isArray()) {
                for (JsonNode p : people) {
                    ObjectNode personNode = objectMapper.createObjectNode();
                    personNode.put("id", p.path("id").asText(""));
                    personNode.put("status", p.path("status").asText(""));

                    ArrayNode phones = objectMapper.createArrayNode();
                    JsonNode phoneNumbers = p.path("phone_numbers");
                    if (phoneNumbers.isArray()) {
                        for (JsonNode phone : phoneNumbers) {
                            ObjectNode phoneItem = objectMapper.createObjectNode();
                            phoneItem.put("type", phone.path("type_cd").asText(phone.path("type").asText("")));
                            phoneItem.put("number", phone.path("sanitized_number").asText(
                                    phone.path("raw_number").asText("")));
                            phoneItem.put("status", phone.path("status_cd").asText(""));
                            phones.add(phoneItem);
                        }
                    }
                    personNode.set("phoneNumbers", phones);
                    peopleOut.add(personNode);
                }
            }
            result.set("people", peopleOut);
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("Could not parse Apollo webhook_result JSON, returning raw payload", ex);
            return rawJson;
        }
    }
}