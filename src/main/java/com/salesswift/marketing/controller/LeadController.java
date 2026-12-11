package com.salesswift.marketing.controller;

import com.salesswift.marketing.service.LeadService;
import com.salesswift.marketing.service.LeadService.BulkLeadEnrichRequest;
import com.salesswift.marketing.service.LeadService.LeadEnrichRequest;
import com.salesswift.marketing.service.LeadService.LeadSearchRequest;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;

@RestController
@RequestMapping("/api/leads")
public class LeadController {

    private final LeadService leadService;

    public LeadController(LeadService leadService) {
        this.leadService = leadService;
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<String> handleApolloError(RestClientResponseException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ex.getResponseBodyAsString());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<String> handleProcessingError(IllegalStateException ex) {
        return ResponseEntity.internalServerError()
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"" + ex.getMessage() + "\"}");
    }

    @GetMapping(value = "/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> checkHealth() {
        return ResponseEntity.ok(leadService.checkHealth());
    }

    @PostMapping(value = "/search", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> searchLeads(@RequestBody(required = false) LeadSearchRequest request) {
        return ResponseEntity.ok(leadService.searchLeads(request));
    }

    @PostMapping(value = "/enrich", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> enrichLead(@RequestBody LeadEnrichRequest request) {
        return ResponseEntity.ok(leadService.enrichLeadSummary(request));
    }

    @PostMapping(value = "/enrich/raw", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> enrichLeadRaw(@RequestBody LeadEnrichRequest request) {
        return ResponseEntity.ok(leadService.enrichLeadRaw(request));
    }

    @PostMapping(value = "/enrich/complete", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> enrichLeadComplete(
            @RequestBody LeadEnrichRequest request,
            @RequestParam(defaultValue = "4") int maxPolls,
            @RequestParam(defaultValue = "3000") long pollIntervalMs) {
        return ResponseEntity.ok(leadService.enrichLeadComplete(request, maxPolls, pollIntervalMs));
    }

    @PostMapping(value = "/enrich/bulk", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> enrichLeadsBulk(@RequestBody BulkLeadEnrichRequest request) {
        return ResponseEntity.ok(leadService.enrichLeadsBulk(request));
    }

    @GetMapping(value = "/enrich/phone-result/{requestId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> pollPhoneResult(
            @PathVariable String requestId,
            @RequestParam(defaultValue = "false") boolean summary) {
        return ResponseEntity.ok(leadService.getPhoneEnrichmentResult(requestId, summary));
    }

    @GetMapping(value = "/organization", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getOrganization(@RequestParam String domain) {
        return ResponseEntity.ok(leadService.enrichOrganization(domain));
    }

    @PostMapping(value = "/organizations/search", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> searchOrganizations(@RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.ok(leadService.searchOrganizations(body));
    }

    @PostMapping(value = "/organizations/bulk", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> enrichOrganizationsBulk(@RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(leadService.enrichOrganizationsBulk(body));
    }

    @GetMapping(value = "/organizations/{organizationId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getCompleteOrganization(@PathVariable String organizationId) {
        return ResponseEntity.ok(leadService.getCompleteOrganization(organizationId));
    }

    @GetMapping(value = "/organizations/{organizationId}/job-postings",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getOrganizationJobPostings(@PathVariable String organizationId) {
        return ResponseEntity.ok(leadService.getOrganizationJobPostings(organizationId));
    }

    @GetMapping(value = "/person/{personId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getCompletePerson(@PathVariable String personId) {
        return ResponseEntity.ok(leadService.getCompletePerson(personId));
    }

    @PostMapping(value = "/webhook/phone", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> receivePhoneWebhook(@RequestBody String payload) {
        return ResponseEntity.ok(leadService.recordPhoneWebhook(payload));
    }
}