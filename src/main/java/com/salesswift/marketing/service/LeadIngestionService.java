package com.salesswift.marketing.service;

import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Imports target accounts & contacts from CSV into the Section 9 data model
 * (Account + Contact + Signal), enforcing US/Canada GDPR scope and Do-Not-Contact rules.
 */
@Service
public class LeadIngestionService {

    private final AccountRepository accountRepo;
    private final ContactRepository contactRepo;
    private final SignalRepository signalRepo;
    private final ComplianceService complianceService;
    private final HubSpotSyncService hubSpotSyncService;

    public LeadIngestionService(
            AccountRepository accountRepo,
            ContactRepository contactRepo,
            SignalRepository signalRepo,
            ComplianceService complianceService,
            HubSpotSyncService hubSpotSyncService) {
        this.accountRepo = accountRepo;
        this.contactRepo = contactRepo;
        this.signalRepo = signalRepo;
        this.complianceService = complianceService;
        this.hubSpotSyncService = hubSpotSyncService;
    }

    public List<Contact> importCsv(MultipartFile file) throws Exception {
        List<Contact> saved = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {

            String line;
            boolean isHeader = true;
            while ((line = reader.readLine()) != null) {
                if (isHeader) {
                    isHeader = false;
                    continue;
                }
                if (line.isBlank()) continue;

                String[] row = line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1);
                if (row.length < 5) continue;

                String firstName = clean(row[0]);
                String lastName = clean(row[1]);
                String email = clean(row[2]).toLowerCase(Locale.ROOT);
                String title = clean(row[3]);
                String company = clean(row[4]);
                String linkedinUrl = row.length > 5 ? clean(row[5]) : "";
                String signalText = row.length > 6 ? clean(row[6]) : "SAP + EDI Stack";
                String country = row.length > 7 && !clean(row[7]).isBlank() ? clean(row[7]) : "US";
                String sourceUrl = row.length > 8 ? clean(row[8]) : "";
                OfferLine offerLine = row.length > 9 ? parseOfferLine(clean(row[9]), signalText) : inferOfferLine(title + " " + signalText);

                if (email.isEmpty() || contactRepo.findByEmailIgnoreCase(email).isPresent()) {
                    continue;
                }

                String domain = email.contains("@") ? email.substring(email.indexOf('@') + 1) : company.toLowerCase(Locale.ROOT) + ".unknown";

                // Enforce Section 5 GDPR (US/Canada only) & DNC rules before importing
                var check = complianceService.checkProspectEligibility(company, domain, email, country, true);
                if (!check.allowed()) {
                    continue;
                }

                Account account = accountRepo.findByDomainIgnoreCase(domain).orElseGet(() -> {
                    Account a = new Account();
                    a.setCompanyName(company);
                    a.setDomain(domain);
                    a.setOfferLine(offerLine);
                    a.setCountry(country);
                    int score = calculateIcpScore(title, signalText);
                    a.setFitScore(Math.min(40, score / 2));
                    a.setIntentScore(Math.min(35, score / 3));
                    a.setTimingScore(Math.max(0, score - a.getFitScore() - a.getIntentScore()));
                    a.setIcpScore(score);
                    a.setStatus(score >= 70 ? AccountStatus.SCANNED : AccountStatus.BELOW_THRESHOLD);
                    a.setHubspotCompanyId(hubSpotSyncService.upsertCompany(a));
                    return accountRepo.save(a);
                });

                Signal sig = new Signal();
                sig.setAccount(account);
                sig.setOfferLine(offerLine);
                sig.setTriggerType("CSV Signal Import");
                sig.setSummary(signalText);
                sig.setSourceLink(sourceUrl);
                sig.setDateFound(LocalDate.now());
                signalRepo.save(sig);

                Contact contact = new Contact();
                contact.setAccount(account);
                contact.setFirstName(firstName);
                contact.setLastName(lastName);
                contact.setEmail(email);
                contact.setRoleTitle(title);
                contact.setLinkedinUrl(linkedinUrl);
                contact.setCountry(country);
                contact.setSource("CSV/Apollo");
                contact.setHubspotContactId(hubSpotSyncService.upsertContact(contact));
                saved.add(contactRepo.save(contact));
            }
        }
        return saved;
    }

    private OfferLine parseOfferLine(String raw, String fallbackSignal) {
        if (raw == null || raw.isBlank()) return inferOfferLine(fallbackSignal);
        try {
            return OfferLine.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return inferOfferLine(raw + " " + fallbackSignal);
        }
    }

    private OfferLine inferOfferLine(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (lower.contains("plm") || lower.contains("agile") || lower.contains("teamcenter") && !lower.contains("variant")) {
            return OfferLine.PLM_SERVICES;
        }
        if (lower.contains("boomi") || lower.contains("pi/po") || lower.contains("cpi") || lower.contains("integration suite")) {
            return OfferLine.INTEGRATION_MIDDLEWARE;
        }
        if (lower.contains("variant") || lower.contains("configure-to-order") || lower.contains("agentic") || lower.contains("ai")) {
            return OfferLine.AGENTIC_AI_PLM_ERP;
        }
        return OfferLine.EDI_SAP_ORDER_AUTOMATION;
    }

    private String clean(String value) {
        return value == null ? "" : value.trim().replaceAll("^\"|\"$", "");
    }

    private int calculateIcpScore(String title, String signal) {
        int score = 55;
        String combined = (title + " " + signal).toLowerCase(Locale.ROOT);
        if (combined.contains("sap") || combined.contains("plm") || combined.contains("teamcenter") || combined.contains("boomi")) score += 15;
        if (combined.contains("edi") || combined.contains("migration") || combined.contains("cpi") || combined.contains("variant")) score += 15;
        if (combined.contains("manager") || combined.contains("director") || combined.contains("lead") || combined.contains("vp") || combined.contains("cto")) score += 10;
        return Math.min(score, 100);
    }
}
