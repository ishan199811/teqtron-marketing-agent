package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.ClaudeApiClient.ClaudeOptions;
import com.salesswift.marketing.service.ClaudeApiClient.ModelTier;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Researcher Sub-Agent (Section 6 & 7):
 * Triggered ONLY for accounts scoring >= 70.
 * Tools allowed: Web Fetch, Apollo enrich, Knowledge Base (NO send tools).
 * Produces a One-Page Account Brief (trigger + source link, likely pain, 2-3 verified contacts, best offer line).
 */
@Service
public class ResearcherAgentService {

    private static final Logger log = LoggerFactory.getLogger(ResearcherAgentService.class);

    private final ClaudeApiClient claudeClient;
    private final LeadService apolloService;
    private final KnowledgeBaseService knowledgeBaseService;
    private final ComplianceService complianceService;
    private final HubSpotSyncService hubSpotSyncService;
    private final AccountRepository accountRepo;
    private final ContactRepository contactRepo;
    private final SignalRepository signalRepo;
    private final AccountBriefRepository briefRepo;
    private final OfferLineIcpRepository icpRepo;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${apollo.api-key:}")
    private String apolloApiKey;

    @Value("${teqtron.pilot.min-research-score:70}")
    private int minResearchScore;

    public ResearcherAgentService(
            ClaudeApiClient claudeClient,
            LeadService apolloService,
            KnowledgeBaseService knowledgeBaseService,
            ComplianceService complianceService,
            HubSpotSyncService hubSpotSyncService,
            AccountRepository accountRepo,
            ContactRepository contactRepo,
            SignalRepository signalRepo,
            AccountBriefRepository briefRepo,
            OfferLineIcpRepository icpRepo) {
        this.claudeClient = claudeClient;
        this.apolloService = apolloService;
        this.knowledgeBaseService = knowledgeBaseService;
        this.complianceService = complianceService;
        this.hubSpotSyncService = hubSpotSyncService;
        this.accountRepo = accountRepo;
        this.contactRepo = contactRepo;
        this.signalRepo = signalRepo;
        this.briefRepo = briefRepo;
        this.icpRepo = icpRepo;
    }

    public AccountBrief researchAccount(Account account) {
        if (account.getIcpScore() < minResearchScore) {
            throw new IllegalStateException("Account " + account.getCompanyName()
                    + " score (" + account.getIcpScore() + ") is below research threshold (" + minResearchScore + ").");
        }

        List<Signal> signals = signalRepo.findByAccountIdOrderByDateFoundDesc(account.getId());
        Signal primarySignal = signals.isEmpty() ? null : signals.get(0);
        OfferLineIcp icp = icpRepo.findByOfferLine(account.getOfferLine()).orElse(null);

        // 1. Ensure 2-3 verified contacts exist for this account (via Apollo search/enrich if configured)
        List<Contact> contacts = new ArrayList<>(contactRepo.findByAccountId(account.getId()));
        if (contacts.isEmpty() && apolloApiKey != null && !apolloApiKey.isBlank()) {
            contacts.addAll(findAndSaveApolloContacts(account, icp));
        }

        // 2. Build One-Page Brief using Claude STRONG model + Web Fetch + Knowledge Base
        String kbContext = knowledgeBaseService.buildKnowledgeContext(account.getOfferLine());
        String contactListSummary = contacts.stream()
                .map(c -> c.getFullName() + " — " + c.getRoleTitle() + " (" + c.getEmail() + ")")
                .reduce((a, b) -> a + "; " + b)
                .orElse("Pending contact enrichment via Apollo");

        AccountBrief brief = new AccountBrief();
        brief.setAccount(account);
        brief.setChosenOfferLine(account.getOfferLine());
        brief.setWhyNow(primarySignal != null ? primarySignal.getSummary() : "Matched ICP profile for " + account.getOfferLine().getDisplayName());
        brief.setTriggerSourceLink(primarySignal != null ? primarySignal.getSourceLink() : "");
        brief.setRecommendedContactsSummary(contactListSummary);

        if (claudeClient.isConfigured()) {
            try {
                String system = """
                        You are the Teqtron Researcher sub-agent.
                        Write a concise, factual One-Page Account Brief for a Teqtron reviewer.
                        You may ONLY cite Teqtron capabilities and proof points present in the provided Knowledge Base.
                        Return ONLY JSON with keys: whyNow, likelyPain, researchSummary, citedProofPoints.
                        """;

                String user = """
                        Company: %s (Domain: %s, Country: %s, Industry: %s)
                        Chosen Offer Line: %s
                        ICP Score: %d (Fit=%d, Intent=%d, Timing=%d)
                        Primary Trigger: %s
                        Trigger Source URL: %s
                        Target Contacts: %s

                        Approved Teqtron Knowledge Base:
                        %s
                        """.formatted(
                        account.getCompanyName(), account.getDomain(), account.getCountry(), account.getIndustry(),
                        account.getOfferLine().getDisplayName(),
                        account.getIcpScore(), account.getFitScore(), account.getIntentScore(), account.getTimingScore(),
                        brief.getWhyNow(), brief.getTriggerSourceLink(), contactListSummary, kbContext);

                var res = claudeClient.complete(system, user,
                        new ClaudeOptions(ModelTier.STRONG, false, true, true, false, false, account.getId()));
                JsonNode json = claudeClient.parseJsonResponse(res.text());
                brief.setWhyNow(json.path("whyNow").asText(brief.getWhyNow()));
                brief.setLikelyPain(json.path("likelyPain").asText(""));
                brief.setResearchSummary(json.path("researchSummary").asText(""));
                brief.setCitedProofPoints(json.path("citedProofPoints").asText(""));
            } catch (Exception ex) {
                log.warn("Claude Researcher failed for {}, using structured brief fallback: {}", account.getCompanyName(), ex.getMessage());
                populateDeterministicBrief(brief, account, icp);
            }
        } else {
            populateDeterministicBrief(brief, account, icp);
        }

        brief = briefRepo.save(brief);
        account.setStatus(AccountStatus.RESEARCHED);
        account.setHubspotCompanyId(hubSpotSyncService.upsertCompany(account));
        accountRepo.save(account);
        return brief;
    }

    private void populateDeterministicBrief(AccountBrief brief, Account account, OfferLineIcp icp) {
        brief.setLikelyPain("Operational bottlenecks aligned with " + account.getOfferLine().getDisplayName()
                + " (" + (icp != null ? icp.getTargetSignals() : "") + ").");
        brief.setResearchSummary(account.getCompanyName() + " (" + account.getCountry()
                + ") scored " + account.getIcpScore() + "/100 for " + account.getOfferLine().getDisplayName()
                + ". Trigger: " + brief.getWhyNow());
        brief.setCitedProofPoints(icp != null ? icp.getApprovedProofSummary() : "Teqtron approved Knowledge Base claims");
    }

    private List<Contact> findAndSaveApolloContacts(Account account, OfferLineIcp icp) {
        List<Contact> saved = new ArrayList<>();
        try {
            List<String> titles = icp != null && icp.getBuyerPersonas() != null
                    ? List.of("EDI Manager", "SAP Lead", "PLM Manager", "Integration Lead", "Enterprise Architect", "CTO", "VP Digital Transformation")
                    : List.of("Manager", "Director", "VP");
            var req = new LeadService.LeadSearchRequest(
                    titles,
                    List.of("United States", "Canada"),
                    account.getCompanyName(),
                    1,
                    3
            );
            String raw = apolloService.searchLeads(req);
            JsonNode people = objectMapper.readTree(raw).path("people");
            if (people.isArray()) {
                for (JsonNode p : people) {
                    if (saved.size() >= 3) break;
                    String email = p.path("email").asText("").trim().toLowerCase(Locale.ROOT);
                    if (email.isBlank() || contactRepo.findByEmailIgnoreCase(email).isPresent()) continue;

                    String country = p.path("country").asText(account.getCountry() != null ? account.getCountry() : "US");
                    var eligibility = complianceService.checkProspectEligibility(
                            account.getCompanyName(), account.getDomain(), email, country, true);
                    if (!eligibility.allowed()) continue;

                    Contact c = new Contact();
                    c.setAccount(account);
                    c.setFirstName(p.path("first_name").asText(""));
                    c.setLastName(p.path("last_name").asText(""));
                    c.setEmail(email);
                    c.setRoleTitle(p.path("title").asText(""));
                    c.setLinkedinUrl(p.path("linkedin_url").asText(""));
                    c.setCountry(country);
                    c.setSource("Apollo");
                    c.setHubspotContactId(hubSpotSyncService.upsertContact(c));
                    saved.add(contactRepo.save(c));
                }
            }
        } catch (Exception ex) {
            log.warn("Apollo contact lookup failed for {}: {}", account.getCompanyName(), ex.getMessage());
        }
        return saved;
    }
}
