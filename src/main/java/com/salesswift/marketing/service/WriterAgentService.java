package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.ClaudeApiClient.ClaudeOptions;
import com.salesswift.marketing.service.ClaudeApiClient.ModelTier;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Writer Sub-Agent (Section 6 & 7):
 * Tools allowed: Knowledge Base, Teqtron Agent Skills, Agent Memory (NO web, NO Apollo, NO HubSpot, NO send tools).
 * Uses Claude FAST model for high-volume drafting.
 * Produces:
 * - 3-touch email sequence (Touch 1 PENDING_REVIEW; Touch 2 Day 4 & Touch 3 Day 8 SCHEDULED_FOLLOWUP)
 * - LinkedIn connection note (< 300 chars, sent by hand)
 * - Weekly LinkedIn company/executive post drafts
 * - Claim verification pass against the approved Knowledge Base (populates claimsFlagged)
 */
@Service
public class WriterAgentService {

    private static final Logger log = LoggerFactory.getLogger(WriterAgentService.class);

    private final ClaudeApiClient claudeClient;
    private final KnowledgeBaseService knowledgeBaseService;
    private final SkillLoaderService skillLoader;
    private final AgentMemoryRepository memoryRepo;
    private final ContactRepository contactRepo;
    private final OutreachDraftRepository draftRepo;
    private final AccountRepository accountRepo;

    @Value("${teqtron.pilot.followup-touch2-days:4}")
    private int touch2Days;

    @Value("${teqtron.pilot.followup-touch3-days:8}")
    private int touch3Days;

    public WriterAgentService(
            ClaudeApiClient claudeClient,
            KnowledgeBaseService knowledgeBaseService,
            SkillLoaderService skillLoader,
            AgentMemoryRepository memoryRepo,
            ContactRepository contactRepo,
            OutreachDraftRepository draftRepo,
            AccountRepository accountRepo) {
        this.claudeClient = claudeClient;
        this.knowledgeBaseService = knowledgeBaseService;
        this.skillLoader = skillLoader;
        this.memoryRepo = memoryRepo;
        this.contactRepo = contactRepo;
        this.draftRepo = draftRepo;
        this.accountRepo = accountRepo;
    }

    public List<OutreachDraft> draftForBrief(AccountBrief brief) {
        Account account = brief.getAccount();
        List<Contact> contacts = contactRepo.findByAccountId(account.getId());
        if (contacts.isEmpty()) {
            log.info("No contacts available yet for account {}, skipping outreach sequence drafting.", account.getCompanyName());
            return List.of();
        }
        Contact primaryContact = contacts.stream().filter(c -> !c.isOptedOut()).findFirst().orElse(null);
        if (primaryContact == null) {
            return List.of();
        }

        String coldEmailSkill = skillLoader.loadSkill("teqtron-cold-email");
        String linkedinNoteSkill = skillLoader.loadSkill("teqtron-linkedin-note");
        String kbContext = knowledgeBaseService.buildKnowledgeContext(brief.getChosenOfferLine());
        String memoryContext = buildMemoryContext(brief.getChosenOfferLine());

        DraftBundle bundle;
        if (claudeClient.isConfigured()) {
            bundle = draftViaClaude(brief, primaryContact, coldEmailSkill, linkedinNoteSkill, kbContext, memoryContext);
        } else {
            bundle = buildFallbackDraftBundle(brief, primaryContact);
        }

        // Enforce strict < 300 char LinkedIn note limit
        String safeLinkedinNote = enforceLinkedinLimit(bundle.linkedinNote);

        // Merge Claude self-check flags + deterministic KB verification flags
        List<String> allFlags = new ArrayList<>(bundle.claimsFlagged);
        String combinedText = bundle.email1Subject + "\n" + bundle.email1Body + "\n"
                + bundle.email2Body + "\n" + bundle.email3Body + "\n" + safeLinkedinNote;
        for (String detFlag : knowledgeBaseService.verifyClaimsAgainstKnowledgeBase(brief.getChosenOfferLine(), combinedText)) {
            if (!allFlags.contains(detFlag)) {
                allFlags.add(detFlag);
            }
        }
        if (brief.getTriggerSourceLink() == null || brief.getTriggerSourceLink().isBlank()) {
            allFlags.add("Missing clickable trigger source URL — reviewer should verify trigger before approving.");
        }
        String flagsSerialized = allFlags.isEmpty() ? null : String.join("\n", allFlags);

        String seqId = UUID.randomUUID().toString();
        List<OutreachDraft> saved = new ArrayList<>();

        saved.add(draftRepo.save(buildDraft(account, brief, primaryContact, brief.getChosenOfferLine(),
                DraftChannel.EMAIL_TOUCH_1, seqId, bundle.email1Subject, bundle.email1Body,
                flagsSerialized, DraftStatus.PENDING_REVIEW, null)));

        saved.add(draftRepo.save(buildDraft(account, brief, primaryContact, brief.getChosenOfferLine(),
                DraftChannel.EMAIL_TOUCH_2, seqId, bundle.email2Subject, bundle.email2Body,
                flagsSerialized, DraftStatus.SCHEDULED_FOLLOWUP, LocalDate.now().plusDays(touch2Days))));

        saved.add(draftRepo.save(buildDraft(account, brief, primaryContact, brief.getChosenOfferLine(),
                DraftChannel.EMAIL_TOUCH_3, seqId, bundle.email3Subject, bundle.email3Body,
                flagsSerialized, DraftStatus.SCHEDULED_FOLLOWUP, LocalDate.now().plusDays(touch3Days))));

        saved.add(draftRepo.save(buildDraft(account, brief, primaryContact, brief.getChosenOfferLine(),
                DraftChannel.LINKEDIN_NOTE, seqId, "LinkedIn Connection Note", safeLinkedinNote,
                flagsSerialized, DraftStatus.PENDING_REVIEW, null)));

        account.setStatus(AccountStatus.DRAFTED);
        accountRepo.save(account);
        return saved;
    }

    public OutreachDraft draftWeeklyLinkedInPost(OfferLine offerLine, String authorLabel) {
        String postSkill = skillLoader.loadSkill("teqtron-linkedin-post");
        String kbContext = knowledgeBaseService.buildKnowledgeContext(offerLine);
        String memoryContext = buildMemoryContext(offerLine);

        String title;
        String body;
        List<String> flags = new ArrayList<>();

        if (claudeClient.isConfigured()) {
            String system = """
                    You are the Teqtron Writer sub-agent drafting a weekly LinkedIn post.
                    Follow this skill strictly:
                    %s

                    Approved Teqtron Knowledge Base (ONLY cite facts from here):
                    %s

                    Learnings from Memory:
                    %s

                    Return ONLY valid JSON: { "title": "...", "body": "...", "claimsFlagged": ["..."] }
                    """.formatted(postSkill, kbContext, memoryContext);

            String user = "Draft one weekly LinkedIn post for offer line '%s' to be published by '%s'."
                    .formatted(offerLine.getDisplayName(), authorLabel);

            var res = claudeClient.complete(system, user,
                    new ClaudeOptions(ModelTier.FAST, false, false, false, false, false, null));
            JsonNode json = claudeClient.parseJsonResponse(res.text());
            title = json.path("title").asText(offerLine.getDisplayName() + " — Weekly Perspective");
            body = json.path("body").asText("");
            if (json.path("claimsFlagged").isArray()) {
                json.path("claimsFlagged").forEach(n -> flags.add(n.asText()));
            }
        } else {
            title = offerLine.getDisplayName() + " — Weekly Practitioner Note";
            body = "Teams running " + offerLine.getDisplayName()
                    + " hit the same bottleneck: brittle manual checks and undocumented handoffs that slow every change.\n\n"
                    + "At Teqtron, we pair domain delivery with human-approved AI agents so engineering and IT teams stay in control of every rule before it reaches production.\n\n"
                    + "If you own " + offerLine.getDisplayName().toLowerCase(Locale.ROOT)
                    + " at a manufacturer or distributor, how is your team handling exceptions today?";
        }

        flags.addAll(knowledgeBaseService.verifyClaimsAgainstKnowledgeBase(offerLine, body));

        OutreachDraft post = new OutreachDraft();
        post.setOfferLine(offerLine);
        post.setChannel(DraftChannel.LINKEDIN_POST);
        post.setTargetPersonaOrAuthor(authorLabel);
        post.setSubject(title);
        post.setBody(body);
        post.setOriginalSubject(title);
        post.setOriginalBody(body);
        post.setTriggerCitation("Weekly LinkedIn post schedule — " + offerLine.getDisplayName());
        post.setClaimsFlagged(flags.isEmpty() ? null : String.join("\n", flags));
        post.setStatus(DraftStatus.PENDING_REVIEW);
        return draftRepo.save(post);
    }

    private DraftBundle draftViaClaude(
            AccountBrief brief, Contact contact,
            String emailSkill, String linkedinSkill,
            String kbContext, String memoryContext) {
        try {
            String system = """
                    You are the Teqtron Writer sub-agent.
                    You have NO send tools. You draft outreach strictly grounded in the Knowledge Base.

                    === TEQTRON COLD EMAIL SKILL ===
                    %s

                    === TEQTRON LINKEDIN NOTE SKILL ===
                    %s

                    === APPROVED KNOWLEDGE BASE ===
                    %s

                    === MEMORY (PAST REJECTION REASONS & LEARNINGS) ===
                    %s

                    Return ONLY valid JSON with keys:
                    email1Subject, email1Body, email2Subject, email2Body, email3Subject, email3Body, linkedinNote, claimsFlagged (string array).
                    """.formatted(emailSkill, linkedinSkill, kbContext, memoryContext);

            String user = """
                    Account: %s (%s)
                    Contact: %s (%s)
                    Offer Line: %s
                    Why Now (Trigger): %s
                    Trigger Source: %s
                    Likely Pain: %s
                    Brief Summary: %s
                    Approved Proof to Cite: %s

                    Draft the 3-touch email sequence and the <300 character LinkedIn note.
                    Check every claim against the Knowledge Base and put any unverified claim in claimsFlagged.
                    """.formatted(
                    brief.getAccount().getCompanyName(), brief.getAccount().getIndustry(),
                    contact.getFullName(), contact.getRoleTitle(),
                    brief.getChosenOfferLine().getDisplayName(),
                    brief.getWhyNow(), brief.getTriggerSourceLink(),
                    brief.getLikelyPain(), brief.getResearchSummary(), brief.getCitedProofPoints());

            var res = claudeClient.complete(system, user,
                    new ClaudeOptions(ModelTier.FAST, false, false, false, false, false, brief.getAccount().getId()));
            JsonNode json = claudeClient.parseJsonResponse(res.text());
            List<String> flags = new ArrayList<>();
            if (json.path("claimsFlagged").isArray()) {
                json.path("claimsFlagged").forEach(n -> {
                    String s = n.asText("");
                    if (!s.isBlank()) flags.add(s);
                });
            }
            return new DraftBundle(
                    json.path("email1Subject").asText("Quick question on " + brief.getChosenOfferLine().getDisplayName()),
                    json.path("email1Body").asText(""),
                    json.path("email2Subject").asText("Follow-up: " + brief.getChosenOfferLine().getDisplayName()),
                    json.path("email2Body").asText(""),
                    json.path("email3Subject").asText("Closing the loop"),
                    json.path("email3Body").asText(""),
                    json.path("linkedinNote").asText(""),
                    flags
            );
        } catch (Exception ex) {
            log.warn("Claude Writer failed for {}, falling back to structured template: {}",
                    brief.getAccount().getCompanyName(), ex.getMessage());
            return buildFallbackDraftBundle(brief, contact);
        }
    }

    private DraftBundle buildFallbackDraftBundle(AccountBrief brief, Contact contact) {
        String first = contact.getFirstName() != null && !contact.getFirstName().isBlank() ? contact.getFirstName() : "there";
        String company = brief.getAccount().getCompanyName();
        String offer = brief.getChosenOfferLine().getDisplayName();
        String proof = brief.getCitedProofPoints() != null && !brief.getCitedProofPoints().isBlank()
                ? brief.getCitedProofPoints()
                : "Teqtron's delivery and human-approved AI agents for " + offer;

        String e1Subj = offer + " at " + company;
        String e1Body = "Hi " + first + ",\n\nI saw " + brief.getWhyNow() + ". "
                + "Teams tackling this usually run into manual bottlenecks and undocumented handoffs. "
                + proof + ", with your team approving every rule.\n\n"
                + "Would a 20-minute look be useful to compare notes?";

        String e2Subj = "Follow-up: " + offer;
        String e2Body = "Hi " + first + ",\n\nFollowing up with one concrete note: " + proof
                + ". Happy to share how we structure this without disrupting live operations.\n\n"
                + "Would a short call next week be useful?";

        String e3Subj = "Closing the loop on " + offer;
        String e3Body = "Hi " + first + ",\n\nI won't crowd your inbox—if " + offer
                + " becomes a priority later this quarter, feel free to reply and we can share notes.\n\nBest regards,";

        String liNote = "Hi " + first + ", I saw " + company + "'s recent update (" + offer
                + "). I work on " + offer + " at Teqtron and would be glad to connect and compare notes.";

        return new DraftBundle(e1Subj, e1Body, e2Subj, e2Body, e3Subj, e3Body, liNote,
                List.of("Draft generated with fallback template (configure ANTHROPIC_API_KEY for Claude drafting)."));
    }

    private OutreachDraft buildDraft(
            Account account, AccountBrief brief, Contact contact, OfferLine offerLine,
            DraftChannel channel, String seqId, String subject, String body,
            String claimsFlagged, DraftStatus status, LocalDate scheduledForDate) {
        OutreachDraft d = new OutreachDraft();
        d.setAccount(account);
        d.setBrief(brief);
        d.setContact(contact);
        d.setOfferLine(offerLine);
        d.setChannel(channel);
        d.setSequenceGroupId(seqId);
        d.setSubject(subject);
        d.setBody(body);
        d.setOriginalSubject(subject);
        d.setOriginalBody(body);
        d.setTriggerCitation(brief.getWhyNow());
        d.setTriggerSourceLink(brief.getTriggerSourceLink());
        d.setClaimsFlagged(claimsFlagged);
        d.setStatus(status);
        d.setScheduledForDate(scheduledForDate);
        return d;
    }

    private String buildMemoryContext(OfferLine offerLine) {
        List<AgentMemoryNote> notes = memoryRepo
                .findByActiveTrueAndOfferLineOrActiveTrueAndOfferLineIsNullOrderByCreatedAtDesc(offerLine);
        if (notes.isEmpty()) return "No rejection or tone notes recorded yet.";
        return notes.stream().limit(12)
                .map(n -> "- [" + n.getCategory() + "] " + n.getNote())
                .collect(Collectors.joining("\n"));
    }

    private String enforceLinkedinLimit(String note) {
        if (note == null) return "";
        String trimmed = note.trim();
        return trimmed.length() <= 295 ? trimmed : trimmed.substring(0, 292) + "...";
    }

    private record DraftBundle(
            String email1Subject, String email1Body,
            String email2Subject, String email2Body,
            String email3Subject, String email3Body,
            String linkedinNote, List<String> claimsFlagged) {}
}
