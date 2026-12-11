package com.salesswift.marketing.service;

import com.salesswift.marketing.entity.Contact;
import com.salesswift.marketing.entity.DncCategory;
import com.salesswift.marketing.entity.DoNotContactEntry;
import com.salesswift.marketing.repository.ContactRepository;
import com.salesswift.marketing.repository.DoNotContactRepository;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Enforces Section 5 compliance rules:
 * 1. Do-Not-Contact checked first (customers in active deals, partners, competitors, opt-outs, HubSpot dedup)
 * 2. GDPR geographic gate: US and Canada contacts ONLY during pilot (EU/UK excluded)
 * 3. CAN-SPAM email footer: real sender, Teqtron postal address, working opt-out link
 * 4. Dry-run kill switch for Pilot Step 4
 */
@Service
public class ComplianceService {

    private static final Set<String> EU_UK_BLOCKLIST = Set.of(
            "UK", "GB", "UNITED KINGDOM", "GREAT BRITAIN", "ENGLAND", "SCOTLAND", "WALES",
            "DE", "GERMANY", "FR", "FRANCE", "IT", "ITALY", "ES", "SPAIN", "NL", "NETHERLANDS",
            "BE", "BELGIUM", "SE", "SWEDEN", "DK", "DENMARK", "FI", "FINLAND", "NO", "NORWAY",
            "IE", "IRELAND", "AT", "AUSTRIA", "CH", "SWITZERLAND", "PL", "POLAND", "PT", "PORTUGAL",
            "CZ", "CZECHIA", "RO", "ROMANIA", "HU", "HUNGARY", "GR", "GREECE", "LU", "LUXEMBOURG", "EU"
    );

    private final DoNotContactRepository dncRepo;
    private final ContactRepository contactRepo;
    private final HubSpotSyncService hubSpotSyncService;
    private final Set<String> allowedCountries;
    private final String postalAddress;
    private final String publicBaseUrl;
    private volatile boolean dryRunMode;

    public record ComplianceCheckResult(boolean allowed, String blockCategory, String reason) {
        public static ComplianceCheckResult ok() { return new ComplianceCheckResult(true, null, null); }
        public static ComplianceCheckResult blocked(String category, String reason) {
            return new ComplianceCheckResult(false, category, reason);
        }
    }

    public ComplianceService(
            DoNotContactRepository dncRepo,
            ContactRepository contactRepo,
            HubSpotSyncService hubSpotSyncService,
            @Value("${teqtron.pilot.allowed-countries:US,USA,UNITED STATES,CA,CANADA}") String allowedCountriesCsv,
            @Value("${teqtron.pilot.postal-address:Teqtron Inc., 1234 Enterprise Way, Suite 400, Troy, MI 48084, USA}") String postalAddress,
            @Value("${teqtron.pilot.public-base-url:http://localhost:8080}") String publicBaseUrl,
            @Value("${teqtron.pilot.dry-run:true}") boolean dryRunMode) {
        this.dncRepo = dncRepo;
        this.contactRepo = contactRepo;
        this.hubSpotSyncService = hubSpotSyncService;
        this.allowedCountries = Arrays.stream(allowedCountriesCsv.split(","))
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(s -> !s.isBlank())
                .collect(Collectors.toSet());
        this.postalAddress = postalAddress;
        this.publicBaseUrl = publicBaseUrl.endsWith("/") ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
        this.dryRunMode = dryRunMode;
    }

    public boolean isDryRunMode() {
        return dryRunMode;
    }

    public void setDryRunMode(boolean dryRunMode) {
        this.dryRunMode = dryRunMode;
    }

    public boolean isCountryAllowedForPilot(String country) {
        if (country == null || country.isBlank()) {
            return false; // Require verified US or Canada location for pilot GDPR safety
        }
        String normalized = country.trim().toUpperCase(Locale.ROOT);
        if (EU_UK_BLOCKLIST.contains(normalized)) {
            return false;
        }
        return allowedCountries.contains(normalized);
    }

    public ComplianceCheckResult checkProspectEligibility(String companyName, String domain, String email, String country, boolean checkHubSpot) {
        // 1. GDPR Geographic Gate (US & Canada only in pilot)
        if (!isCountryAllowedForPilot(country)) {
            return ComplianceCheckResult.blocked("GDPR_GEO",
                    "Excluded by pilot geographic scope (US and Canada only; EU/UK excluded). Country=" + country);
        }

        // 2. Local Do-Not-Contact check (customers, partners, competitors, opt-outs)
        if (email != null && !email.isBlank()) {
            if (dncRepo.existsByEmailIgnoreCase(email.trim())) {
                return ComplianceCheckResult.blocked("DNC", "Email is on the Do-Not-Contact list: " + email);
            }
            var existingContact = contactRepo.findByEmailIgnoreCase(email.trim());
            if (existingContact.isPresent() && existingContact.get().isOptedOut()) {
                return ComplianceCheckResult.blocked("OPT_OUT", "Contact previously opted out: " + email);
            }
        }
        if (domain != null && !domain.isBlank() && dncRepo.existsByDomainIgnoreCase(domain.trim())) {
            return ComplianceCheckResult.blocked("DNC", "Domain is on the Do-Not-Contact list: " + domain);
        }
        if (companyName != null && !companyName.isBlank() && dncRepo.existsByCompanyNameIgnoreCase(companyName.trim())) {
            return ComplianceCheckResult.blocked("DNC", "Company is on the Do-Not-Contact list: " + companyName);
        }

        // 3. HubSpot System-of-Record pre-check (existing contacts, active deals, customers, opt-outs)
        if (checkHubSpot) {
            var hsCheck = hubSpotSyncService.checkExistingOrRestricted(domain, email);
            if (hsCheck.blocked()) {
                return ComplianceCheckResult.blocked("HUBSPOT_DNC", hsCheck.reason());
            }
        }

        return ComplianceCheckResult.ok();
    }

    public ComplianceCheckResult checkBeforeSending(Contact contact) {
        if (contact == null) {
            return ComplianceCheckResult.blocked("INVALID", "Missing recipient contact.");
        }
        if (contact.isOptedOut()) {
            return ComplianceCheckResult.blocked("OPT_OUT", "Recipient has opted out.");
        }
        String domain = contact.getAccount() != null ? contact.getAccount().getDomain() : null;
        String company = contact.getAccount() != null ? contact.getAccount().getCompanyName() : null;
        return checkProspectEligibility(company, domain, contact.getEmail(), contact.getCountry(), false);
    }

    public String appendCanSpamFooter(String emailBody, String senderDisplayName, Contact contact) {
        String unsubscribeUrl = publicBaseUrl + "/api/v1/unsubscribe/" + contact.getUnsubscribeToken();
        String safeBody = emailBody == null ? "" : emailBody.trim();
        return safeBody
                + "\n\n--\n"
                + senderDisplayName + "\n"
                + postalAddress + "\n"
                + "If you'd prefer not to hear from us, opt out anytime: " + unsubscribeUrl;
    }

    public DoNotContactEntry addOptOutToDnc(Contact contact, String addedBy) {
        DoNotContactEntry entry = new DoNotContactEntry();
        entry.setEmail(contact.getEmail());
        if (contact.getAccount() != null) {
            entry.setCompanyName(contact.getAccount().getCompanyName());
        }
        entry.setCategory(DncCategory.OPTED_OUT);
        entry.setReason("Recipient opted out via CAN-SPAM unsubscribe link or reply");
        entry.setAddedBy(addedBy);
        return dncRepo.save(entry);
    }
}
