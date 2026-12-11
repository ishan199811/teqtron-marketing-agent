package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.ClaudeApiClient.ClaudeOptions;
import com.salesswift.marketing.service.ClaudeApiClient.ModelTier;
import java.time.LocalDate;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Prospector Sub-Agent (Section 6 & 7):
 * Tools allowed: Apollo search, Claude Web Search, HubSpot read (NO web fetch, NO send tools).
 * Finds accounts per offer line, collects public signals with source URLs, scores Fit+Intent+Timing (0-100),
 * drops DNC / HubSpot duplicates / EU-UK contacts.
 */
@Service
public class ProspectorAgentService {

    private static final Logger log = LoggerFactory.getLogger(ProspectorAgentService.class);

    private final ClaudeApiClient claudeClient;
    private final LeadService apolloService;
    private final ComplianceService complianceService;
    private final HubSpotSyncService hubSpotSyncService;
    private final AccountRepository accountRepo;
    private final SignalRepository signalRepo;
    private final ApiCostLogRepository costLogRepo;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${apollo.api-key:}")
    private String apolloApiKey;

    @Value("${teqtron.pilot.min-research-score:70}")
    private int minResearchScore;

    public record ProspectorOutcome(
            int scanned,
            int qualified,
            int droppedDnc,
            int droppedGeo,
            List<Account> qualifiedAccounts
    ) {}

    public ProspectorAgentService(
            ClaudeApiClient claudeClient,
            LeadService apolloService,
            ComplianceService complianceService,
            HubSpotSyncService hubSpotSyncService,
            AccountRepository accountRepo,
            SignalRepository signalRepo,
            ApiCostLogRepository costLogRepo) {
        this.claudeClient = claudeClient;
        this.apolloService = apolloService;
        this.complianceService = complianceService;
        this.hubSpotSyncService = hubSpotSyncService;
        this.accountRepo = accountRepo;
        this.signalRepo = signalRepo;
        this.costLogRepo = costLogRepo;
    }

    public ProspectorOutcome prospectForOfferLine(OfferLineIcp icp, List<AgentMemoryNote> memoryNotes) {
        int scanned = 0;
        int droppedDnc = 0;
        int droppedGeo = 0;
        List<Account> qualified = new ArrayList<>();

        List<CandidateLead> candidates = new ArrayList<>();

        // 1. Gather candidate accounts from Apollo Organization Search if Apollo key is configured
        if (apolloApiKey != null && !apolloApiKey.isBlank()) {
            candidates.addAll(fetchApolloOrganizations(icp));
        }

        // 2. Discover public web signals + score candidates via Claude (Web Search + MCP read tools ONLY)
        if (claudeClient.isConfigured()) {
            candidates.addAll(discoverAndScoreViaClaude(icp, candidates, memoryNotes));
        }

        // 3. Enforce Rules (DNC, HubSpot dedup, GDPR US/CA-only) & persist Accounts + Signals
        Set<String> seenDomains = new HashSet<>();
        for (CandidateLead c : candidates) {
            if (c.companyName == null || c.companyName.isBlank()) continue;
            String normalizedDomain = normalizeDomain(c.domain, c.companyName);
            if (!seenDomains.add(normalizedDomain)) continue;

            scanned++;

            // Local dedup
            if (accountRepo.findByDomainIgnoreCase(normalizedDomain).isPresent()
                    || accountRepo.findByCompanyNameIgnoreCase(c.companyName).isPresent()) {
                continue;
            }

            // Compliance pre-check (GDPR US/CA + DNC + HubSpot existing/deals/opt-outs)
            var check = complianceService.checkProspectEligibility(c.companyName, normalizedDomain, null, c.country, true);
            Account account = new Account();
            account.setCompanyName(c.companyName);
            account.setDomain(normalizedDomain);
            account.setOfferLine(icp.getOfferLine());
            account.setCountry(c.country);
            account.setIndustry(c.industry);
            account.setOwner(icp.getPrimaryReviewer());

            if (!check.allowed()) {
                if ("GDPR_GEO".equals(check.blockCategory())) {
                    account.setStatus(AccountStatus.DROPPED_GEO);
                    droppedGeo++;
                } else {
                    account.setStatus(AccountStatus.DROPPED_DNC);
                    droppedDnc++;
                }
                account.setScoreRationale("Dropped by guardrails: " + check.reason());
                accountRepo.save(account);
                continue;
            }

            ScoreBreakdown score = scoreAccount(c, icp);
            account.setFitScore(score.fit);
            account.setIntentScore(score.intent);
            account.setTimingScore(score.timing);
            account.setIcpScore(score.total);
            account.setScoreRationale(score.rationale);
            account.setStatus(score.total >= minResearchScore ? AccountStatus.SCANNED : AccountStatus.BELOW_THRESHOLD);

            String hsId = hubSpotSyncService.upsertCompany(account);
            account.setHubspotCompanyId(hsId);
            account = accountRepo.save(account);

            Signal signal = new Signal();
            signal.setAccount(account);
            signal.setOfferLine(icp.getOfferLine());
            signal.setTriggerType(c.triggerType != null ? c.triggerType : "ICP Signal");
            signal.setSummary(c.signalSummary != null ? c.signalSummary : "Matched " + icp.getDisplayName() + " ICP");
            signal.setSourceLink(c.sourceLink != null ? c.sourceLink : "");
            signal.setDateFound(LocalDate.now());
            signalRepo.save(signal);

            if (score.total >= minResearchScore) {
                qualified.add(account);
            }
        }

        return new ProspectorOutcome(scanned, qualified.size(), droppedDnc, droppedGeo, qualified);
    }

    public ScoreBreakdown scoreAccount(CandidateLead candidate, OfferLineIcp icp) {
        if (candidate.claudeFit != null && candidate.claudeIntent != null && candidate.claudeTiming != null) {
            int fit = clamp(candidate.claudeFit, 0, 40);
            int intent = clamp(candidate.claudeIntent, 0, 35);
            int timing = clamp(candidate.claudeTiming, 0, 25);
            return new ScoreBreakdown(fit, intent, timing, fit + intent + timing,
                    candidate.rationale != null ? candidate.rationale : "Scored by Prospector agent");
        }

        // Deterministic fallback scoring (Fit 0-40, Intent 0-35, Timing 0-25)
        String haystack = ((candidate.industry != null ? candidate.industry : "") + " "
                + (candidate.signalSummary != null ? candidate.signalSummary : "") + " "
                + (candidate.triggerType != null ? candidate.triggerType : "")).toLowerCase(Locale.ROOT);

        int fit = 18;
        int intent = 12;
        int timing = 10;

        if (icp.getSearchKeywords() != null) {
            for (String kw : icp.getSearchKeywords().split(",")) {
                String k = kw.trim().toLowerCase(Locale.ROOT);
                if (!k.isBlank() && haystack.contains(k)) {
                    fit += 6;
                    intent += 6;
                }
            }
        }
        if (candidate.sourceLink != null && !candidate.sourceLink.isBlank()) {
            timing += 10;
        }
        if (haystack.contains("hiring") || haystack.contains("migration") || haystack.contains("retirement") || haystack.contains("upgrade")) {
            intent += 10;
            timing += 5;
        }

        fit = clamp(fit, 0, 40);
        intent = clamp(intent, 0, 35);
        timing = clamp(timing, 0, 25);
        return new ScoreBreakdown(fit, intent, timing, fit + intent + timing,
                "Deterministic ICP scoring (Fit=" + fit + "/40, Intent=" + intent + "/35, Timing=" + timing + "/25)");
    }

    private List<CandidateLead> fetchApolloOrganizations(OfferLineIcp icp) {
        List<CandidateLead> list = new ArrayList<>();
        try {
            List<String> keywords = Arrays.stream((icp.getSearchKeywords() != null ? icp.getSearchKeywords() : "").split(","))
                    .map(String::trim).filter(s -> !s.isBlank()).limit(4).toList();
            Map<String, Object> query = new LinkedHashMap<>();
            query.put("organization_locations", List.of("United States", "Canada"));
            query.put("q_organization_keyword_tags", keywords);
            query.put("page", 1);
            query.put("per_page", Math.min(icp.getWeeklyAccountTarget(), 15));

            String raw = apolloService.searchOrganizations(query);
            logApolloCost("/api/v1/mixed_companies/search", 1);

            JsonNode orgs = objectMapper.readTree(raw).path("organizations");
            if (orgs.isArray()) {
                for (JsonNode org : orgs) {
                    CandidateLead c = new CandidateLead();
                    c.companyName = org.path("name").asText("");
                    c.domain = org.path("primary_domain").asText(org.path("website_url").asText(""));
                    c.country = org.path("country").asText("US");
                    c.industry = org.path("industry").asText("");
                    c.triggerType = "Apollo ICP Match";
                    c.signalSummary = "Organization matched Apollo keywords for " + icp.getDisplayName();
                    c.sourceLink = org.path("website_url").asText("");
                    if (!c.companyName.isBlank()) list.add(c);
                }
            }
        } catch (Exception ex) {
            log.warn("Apollo org search failed for {}: {}", icp.getOfferLine(), ex.getMessage());
        }
        return list;
    }

    private List<CandidateLead> discoverAndScoreViaClaude(OfferLineIcp icp, List<CandidateLead> seedCandidates, List<AgentMemoryNote> memoryNotes) {
        List<CandidateLead> out = new ArrayList<>();
        try {
            String memoryContext = memoryNotes.stream()
                    .map(n -> "- [" + n.getCategory() + "] " + n.getNote())
                    .reduce((a, b) -> a + "\n" + b).orElse("None yet.");

            String system = """
                    You are the Teqtron Prospector sub-agent.
                    Your ONLY job is to find US and Canada companies matching the given Teqtron offer line ICP,
                    identify a verifiable public buying signal (job post, migration, press release, user-group talk),
                    and score each company on Fit (0-40), Intent (0-35), and Timing (0-25).
                    NEVER include EU or UK companies. NEVER scrape LinkedIn. NEVER invent source URLs.
                    Return ONLY a valid JSON array of objects with fields:
                    companyName, domain, country, industry, triggerType, signalSummary, sourceLink, fit (0-40), intent (0-35), timing (0-25), rationale.
                    """;

            String user = """
                    Offer Line: %s
                    Buyers: %s
                    Target Signals: %s
                    Search Keywords: %s
                    Seed Apollo Candidates (optional to enrich/score): %s
                    Past Learnings from Rejections/Memory:
                    %s

                    Find up to %d high-signal US or Canada accounts with verified public triggers and return the JSON array.
                    """.formatted(
                    icp.getDisplayName(),
                    icp.getBuyerPersonas(),
                    icp.getTargetSignals(),
                    icp.getSearchKeywords(),
                    seedCandidates.stream().map(c -> c.companyName + " (" + c.domain + ")").toList(),
                    memoryContext,
                    Math.min(icp.getWeeklyAccountTarget(), 8));

            var res = claudeClient.complete(system, user,
                    new ClaudeOptions(ModelTier.STRONG, true, false, true, true, false, null));
            JsonNode arr = claudeClient.parseJsonResponse(res.text());
            if (arr.isArray()) {
                for (JsonNode item : arr) {
                    CandidateLead c = new CandidateLead();
                    c.companyName = item.path("companyName").asText("");
                    c.domain = item.path("domain").asText("");
                    c.country = item.path("country").asText("US");
                    c.industry = item.path("industry").asText("");
                    c.triggerType = item.path("triggerType").asText("Public Web Signal");
                    c.signalSummary = item.path("signalSummary").asText("");
                    c.sourceLink = item.path("sourceLink").asText("");
                    c.claudeFit = item.path("fit").asInt(20);
                    c.claudeIntent = item.path("intent").asInt(20);
                    c.claudeTiming = item.path("timing").asInt(15);
                    c.rationale = item.path("rationale").asText("");
                    if (!c.companyName.isBlank()) out.add(c);
                }
            }
        } catch (Exception ex) {
            log.warn("Claude Prospector run skipped/failed for {}: {}", icp.getOfferLine(), ex.getMessage());
        }
        return out;
    }

    private void logApolloCost(String endpoint, int credits) {
        ApiCostLog cost = new ApiCostLog();
        cost.setProvider("APOLLO");
        cost.setModelOrEndpoint(endpoint);
        cost.setCreditsUsed(credits);
        cost.setEstimatedUsd(credits * 0.02);
        costLogRepo.save(cost);
    }

    private String normalizeDomain(String domain, String fallbackCompany) {
        if (domain != null && !domain.isBlank()) {
            String d = domain.trim().toLowerCase(Locale.ROOT)
                    .replaceFirst("^https?://", "")
                    .replaceFirst("^www\\.", "");
            int slash = d.indexOf('/');
            if (slash > 0) d = d.substring(0, slash);
            return d;
        }
        return fallbackCompany.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "") + ".unknown";
    }

    private int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public static class CandidateLead {
        public String companyName;
        public String domain;
        public String country;
        public String industry;
        public String triggerType;
        public String signalSummary;
        public String sourceLink;
        public Integer claudeFit;
        public Integer claudeIntent;
        public Integer claudeTiming;
        public String rationale;
    }

    public record ScoreBreakdown(int fit, int intent, int timing, int total, String rationale) {}
}
