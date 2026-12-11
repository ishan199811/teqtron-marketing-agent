package com.salesswift.marketing.controller;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@RestController
@RequestMapping("/api/hubspot")
public class HubSpotController {

    private static final int MAX_FILTER_GROUPS_PER_REQUEST = 5;

    private static final List<String> CONTACT_PROPERTIES = List.of(
            "firstname",
            "lastname",
            "email",
            "phone",
            "company",
            "lifecyclestage",
            "hs_lead_status",
            "createdate");

    private final RestClient restClient;

    public HubSpotController(
            RestClient.Builder builder,
            @Value("${hubspot.base-url:https://api.hubapi.com}") String baseUrl,
            @Value("${hubspot.service-key:}") String serviceKey) {

        this.restClient = builder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + (serviceKey != null ? serviceKey : ""))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @GetMapping("/leads/search")
    public ResponseEntity<?> searchLeads(
            @RequestParam(defaultValue = "sap,edi") List<String> keywords,
            @RequestParam(defaultValue = "lead") String lifecycleStage,
            @RequestParam(defaultValue = "20") int limit) {

        // Keep filter groups concise (max 5 per HubSpot request)
        List<String> fieldsToMatch = List.of("company", "email");
        List<FilterGroup> allFilterGroups = new ArrayList<>();

        for (String rawKeyword : keywords) {
            String term = rawKeyword.trim().toLowerCase();
            if (term.isEmpty()) {
                continue;
            }
            for (String field : fieldsToMatch) {
                List<Filter> filters = new ArrayList<>();
                if (lifecycleStage != null && !lifecycleStage.isBlank()) {
                    filters.add(new Filter("lifecyclestage", "EQ", lifecycleStage.trim()));
                }
                filters.add(new Filter(field, "CONTAINS_TOKEN", term));
                allFilterGroups.add(new FilterGroup(filters));
            }
        }

        if (allFilterGroups.isEmpty()) {
            return ResponseEntity.ok(new HubSpotContactsResponse(List.of(), null));
        }

        int pageSize = Math.min(Math.max(limit, 1), 200);
        Map<String, HubSpotContact> uniqueById = new LinkedHashMap<>();

        try {
            for (int i = 0; i < allFilterGroups.size(); i += MAX_FILTER_GROUPS_PER_REQUEST) {
                List<FilterGroup> batch = allFilterGroups.subList(
                        i, Math.min(i + MAX_FILTER_GROUPS_PER_REQUEST, allFilterGroups.size()));

                SearchRequest requestBody = new SearchRequest(
                        batch,
                        CONTACT_PROPERTIES,
                        pageSize);

                HubSpotContactsResponse response = restClient.post()
                        .uri("/crm/v3/objects/contacts/search")
                        .body(requestBody)
                        .retrieve()
                        .body(HubSpotContactsResponse.class);

                if (response != null && response.results() != null) {
                    for (HubSpotContact contact : response.results()) {
                        uniqueById.putIfAbsent(contact.id(), contact);
                        if (uniqueById.size() >= pageSize) {
                            break;
                        }
                    }
                }
                if (uniqueById.size() >= pageSize) {
                    break;
                }
            }
        } catch (RestClientResponseException ex) {
            HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
            return ResponseEntity
                    .status(status != null ? status : HttpStatus.BAD_GATEWAY)
                    .body(Map.of(
                            "error", "HubSpot Search API error",
                            "hubspotStatus", ex.getStatusCode().value(),
                            "details", ex.getResponseBodyAsString()));
        }

        return ResponseEntity.ok(new HubSpotContactsResponse(
                new ArrayList<>(uniqueById.values()),
                null));
    }

    public record SearchRequest(
            List<FilterGroup> filterGroups,
            List<String> properties,
            int limit) {}

    public record FilterGroup(List<Filter> filters) {}

    public record Filter(
            String propertyName,
            String operator,
            String value) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HubSpotContactsResponse(
            List<HubSpotContact> results,
            Paging paging) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HubSpotContact(
            String id,
            Map<String, String> properties,
            String createdAt,
            String updatedAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Paging(NextPage next) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NextPage(String after, String link) {}
}