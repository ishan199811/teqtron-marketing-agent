package com.salesswift.marketing.config;

import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Seeds Teqtron's 4 Offer Line ICPs, approved Knowledge Base claims/voice rules (Pages 2-4),
 * and default secondary-domain sending inbox idempotently on first boot.
 */
@Component
public class TeqtronSeedDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TeqtronSeedDataInitializer.class);

    private final OfferLineIcpRepository icpRepo;
    private final KnowledgeItemRepository knowledgeRepo;
    private final SendingInboxRepository inboxRepo;
    private final AccountRepository accountRepo;
    private final ContactRepository contactRepo;
    private final SignalRepository signalRepo;
    private final AccountBriefRepository briefRepo;
    private final OutreachDraftRepository draftRepo;
    private final DailyRunLogRepository runLogRepo;
    private final DataSource dataSource;

    @Value("${teqtron.mail.default-sender-email:outreach@teqtron-mail.com}")
    private String defaultSenderEmail;

    @Value("${teqtron.mail.default-sender-name:Teqtron Outreach}")
    private String defaultSenderName;

    @Value("${teqtron.pilot.default-daily-cap-per-inbox:25}")
    private int defaultDailyCap;

    @Value("${teqtron.pilot.seed-demo-data:false}")
    private boolean seedDemoData;

    public TeqtronSeedDataInitializer(
            OfferLineIcpRepository icpRepo,
            KnowledgeItemRepository knowledgeRepo,
            SendingInboxRepository inboxRepo,
            AccountRepository accountRepo,
            ContactRepository contactRepo,
            SignalRepository signalRepo,
            AccountBriefRepository briefRepo,
            OutreachDraftRepository draftRepo,
            DailyRunLogRepository runLogRepo,
            @Autowired(required = false) DataSource dataSource) {
        this.icpRepo = icpRepo;
        this.knowledgeRepo = knowledgeRepo;
        this.inboxRepo = inboxRepo;
        this.accountRepo = accountRepo;
        this.contactRepo = contactRepo;
        this.signalRepo = signalRepo;
        this.briefRepo = briefRepo;
        this.draftRepo = draftRepo;
        this.runLogRepo = runLogRepo;
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        migrateLegacyOutreachDraftsSchema();
        seedIcps();
        seedKnowledgeBase();
        seedDefaultSendingInbox();
        if (seedDemoData && accountRepo.count() == 0) {
            seedIllustrativePilotDemoData();
        }
    }

    /**
     * Cleans up legacy prototype columns left behind by Hibernate ddl-auto=update
     * (old NOT NULL prospect_id FK and narrow ENUM status column on outreach_drafts).
     * Uses DataSource directly (Spring Boot 4 JPA starter does not auto-configure JdbcTemplate).
     */
    public void migrateLegacyOutreachDraftsSchema() {
        if (dataSource == null) {
            log.warn("DataSource not available; skipping legacy MySQL schema migration.");
            return;
        }
        try (Connection conn = dataSource.getConnection()) {
            boolean hasLegacyProspectId = false;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'outreach_drafts' AND COLUMN_NAME = 'prospect_id'");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    hasLegacyProspectId = rs.getInt(1) > 0;
                }
            }

            if (hasLegacyProspectId) {
                List<String> fkNames = new ArrayList<>();
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE "
                                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'outreach_drafts' "
                                + "AND COLUMN_NAME = 'prospect_id' AND REFERENCED_TABLE_NAME IS NOT NULL");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        fkNames.add(rs.getString(1));
                    }
                }

                try (Statement stmt = conn.createStatement()) {
                    for (String fk : fkNames) {
                        stmt.execute("ALTER TABLE outreach_drafts DROP FOREIGN KEY `" + fk + "`");
                    }
                    try {
                        stmt.execute("ALTER TABLE outreach_drafts DROP COLUMN prospect_id");
                        log.info("Migrated legacy outreach_drafts table: dropped obsolete prospect_id column.");
                    } catch (Exception dropEx) {
                        stmt.execute("ALTER TABLE outreach_drafts MODIFY COLUMN prospect_id BIGINT NULL DEFAULT NULL");
                        log.info("Migrated legacy outreach_drafts.prospect_id to nullable BIGINT NULL.");
                    }
                }
            }

            String statusDataType = null;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT DATA_TYPE FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'outreach_drafts' AND COLUMN_NAME = 'status'");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    statusDataType = rs.getString(1);
                }
            }
            if ("enum".equalsIgnoreCase(statusDataType)) {
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("ALTER TABLE outreach_drafts MODIFY COLUMN status VARCHAR(50) NOT NULL");
                    log.info("Migrated legacy outreach_drafts.status from MySQL ENUM to VARCHAR(50).");
                }
            }
        } catch (Exception ex) {
            log.warn("Legacy MySQL schema migration failed: {}", ex.getMessage());
        }
    }

    private void seedIcps() {
        if (icpRepo.count() > 0) return;

        OfferLineIcp edi = new OfferLineIcp();
        edi.setOfferLine(OfferLine.EDI_SAP_ORDER_AUTOMATION);
        edi.setDisplayName(OfferLine.EDI_SAP_ORDER_AUTOMATION.getDisplayName());
        edi.setBuyerPersonas("Manufacturers and distributors on SAP with high EDI order volume. EDI managers, SAP order-to-cash leads, customer service heads");
        edi.setTargetSignals("Job posts for EDI or SAP SD analysts, S/4HANA migrations, new retail or OEM customers, order-entry backlogs");
        edi.setApprovedProofSummary("AI agents that onboard trading partners and validate orders before they reach SAP");
        edi.setSearchKeywords("SAP EDI,SAP SD,S/4HANA,EDI 850,order-to-cash,EDI analyst,trading partner onboarding");
        edi.setWeeklyAccountTarget(12);
        edi.setPrimaryReviewer("edi-lead");
        edi.setBackupReviewer("darshan");

        OfferLineIcp plm = new OfferLineIcp();
        plm.setOfferLine(OfferLine.PLM_SERVICES);
        plm.setDisplayName(OfferLine.PLM_SERVICES.getDisplayName());
        plm.setBuyerPersonas("Engineering IT, PLM program managers, CIOs at discrete manufacturers");
        plm.setTargetSignals("PLM admin or migration job posts, Oracle Agile PLM to Oracle Cloud PLM moves, mergers that combine PLM systems, user-group speaker lists");
        plm.setApprovedProofSummary("Delivery on Siemens Teamcenter, Oracle Agile PLM and Oracle Cloud PLM, and a Boomi connector for Agile PLM");
        plm.setSearchKeywords("Oracle Agile PLM,Oracle Cloud PLM,Siemens Teamcenter,PLM migration,PLM administrator,BOM migration");
        plm.setWeeklyAccountTarget(12);
        plm.setPrimaryReviewer("plm-lead");
        plm.setBackupReviewer("darshan");

        OfferLineIcp integration = new OfferLineIcp();
        integration.setOfferLine(OfferLine.INTEGRATION_MIDDLEWARE);
        integration.setDisplayName(OfferLine.INTEGRATION_MIDDLEWARE.getDisplayName());
        integration.setBuyerPersonas("Integration leads, enterprise architects");
        integration.setTargetSignals("SAP PI/PO retirement plans, Boomi or SAP Integration Suite job posts, landscapes with many ERP systems");
        integration.setApprovedProofSummary("Boomi and SAP Cloud Integration (CPI) builds, including an inbound order flow on CPI");
        integration.setSearchKeywords("SAP PI/PO retirement,SAP Integration Suite,SAP CPI,Boomi architect,middleware migration,multi-ERP integration");
        integration.setWeeklyAccountTarget(12);
        integration.setPrimaryReviewer("integration-lead");
        integration.setBackupReviewer("darshan");

        OfferLineIcp agenticAi = new OfferLineIcp();
        agenticAi.setOfferLine(OfferLine.AGENTIC_AI_PLM_ERP);
        agenticAi.setDisplayName(OfferLine.AGENTIC_AI_PLM_ERP.getDisplayName());
        agenticAi.setBuyerPersonas("CTOs, digital transformation and PLM heads");
        agenticAi.setTargetSignals("AI initiatives named in press or earnings calls, configure-to-order products, variant-configuration problems");
        agenticAi.setApprovedProofSummary("Rule and configuration agents on Teamcenter (in build), and exception-resolution agents");
        agenticAi.setSearchKeywords("Teamcenter variant configuration,configure-to-order,ERP AI agent,PLM AI transformation,product configuration");
        agenticAi.setWeeklyAccountTarget(12);
        agenticAi.setPrimaryReviewer("ai-lead");
        agenticAi.setBackupReviewer("darshan");

        icpRepo.saveAll(List.of(edi, plm, integration, agenticAi));
        log.info("Seeded all 4 Teqtron offer line ICPs.");
    }

    private void seedKnowledgeBase() {
        if (knowledgeRepo.count() > 0) return;

        knowledgeRepo.saveAll(List.of(
                kb(null, KnowledgeType.VOICE_RULE, "Teqtron Core Writing Voice",
                        "Keep messages practical, peer-to-peer, engineering-literate, and concise. Always lead with the verified trigger and cite its source in the brief. Emphasize human-in-the-loop control ('with your team approving every rule'). Never invent customer logos or unapproved ROI numbers.",
                        "Design Doc v1.0 Section 3 & 5"),
                kb(OfferLine.EDI_SAP_ORDER_AUTOMATION, KnowledgeType.APPROVED_CLAIM, "EDI Trading Partner Onboarding & Order Validation Agents",
                        "Teqtron's AI agents map a new trading partner's EDI spec in minutes and validate order lines before bad orders reach SAP S/4HANA or ECC, with the customer's team approving every rule.",
                        "Design Doc v1.0 Section 2 & 3"),
                kb(OfferLine.PLM_SERVICES, KnowledgeType.APPROVED_CLAIM, "Teamcenter, Agile PLM & Oracle Cloud PLM Delivery",
                        "Teqtron has delivered engineering IT and PLM migration work across Siemens Teamcenter, Oracle Agile PLM, and Oracle Cloud PLM, including a Boomi connector for Agile PLM and cutover planning for item, BOM, change-history data, and ERP integrations.",
                        "Design Doc v1.0 Section 2 & 3"),
                kb(OfferLine.INTEGRATION_MIDDLEWARE, KnowledgeType.APPROVED_CLAIM, "Boomi and SAP Cloud Integration (CPI) Delivery",
                        "Teqtron builds enterprise integrations on Boomi and SAP Cloud Integration (CPI), including inbound order flows on CPI and migrations off retiring SAP PI/PO landscapes.",
                        "Design Doc v1.0 Section 2"),
                kb(OfferLine.AGENTIC_AI_PLM_ERP, KnowledgeType.APPROVED_CLAIM, "Teamcenter Variant Configuration & Exception-Resolution Agents",
                        "Teqtron is building two AI agents on Siemens Teamcenter (currently in build): one turns plain-English engineering rules into configuration rules, and the other checks every new variant before it reaches manufacturing, with engineers approving every rule. Teqtron also builds ERP/PLM exception-resolution agents.",
                        "Design Doc v1.0 Section 2 & 3")
        ));
        log.info("Seeded initial Teqtron Knowledge Base items.");
    }

    private void seedDefaultSendingInbox() {
        if (inboxRepo.count() > 0) return;
        String domain = defaultSenderEmail.contains("@")
                ? defaultSenderEmail.substring(defaultSenderEmail.indexOf('@') + 1)
                : "teqtron-mail.com";

        SendingInbox inbox = new SendingInbox();
        inbox.setEmailAddress(defaultSenderEmail);
        inbox.setDisplayName(defaultSenderName);
        inbox.setSendingDomain(domain);
        inbox.setDailyCap(defaultDailyCap);
        inbox.setSpfVerified(false);
        inbox.setDkimVerified(false);
        inbox.setDmarcVerified(false);
        inbox.setWarmed(false);
        inbox.setActive(true);
        inboxRepo.save(inbox);
    }

    /**
     * Loads the illustrative pilot accounts & drafts from Pages 3, 4 & Figure 3 (Page 8)
     * so reviewers can immediately explore all 5 Approval Desk screens before live API keys are connected.
     */
    public int seedIllustrativePilotDemoData() {
        migrateLegacyOutreachDraftsSchema();
        int created = 0;

        created += createDemoPackage(
                "Northfield Components", "northfieldcomponents.example", OfferLine.EDI_SAP_ORDER_AUTOMATION,
                92, 36, 33, 23, "US", "Tier-1 Automotive Supplier",
                "Job Posting", "Two open SAP EDI analyst roles 'to support new OEM programs'; Tier-1 auto supplier on SAP S/4HANA",
                "https://careers.northfieldcomponents.example/sap-edi-analyst",
                "Dana", "Ruiz", "dana.ruiz@northfieldcomponents.example", "EDI and Integration Manager",
                "https://linkedin.com/in/dana-ruiz-example",
                "Onboarding new OEM EDI partners into S/4",
                "Hi Dana,\n\nI saw Northfield is hiring EDI analysts for new OEM programs. Each new trading partner usually means weeks of mapping and testing before orders flow cleanly into SAP. Teqtron's AI agents map a partner's spec in minutes and stop bad order lines before they reach S/4, with your team approving every rule.\n\nWould a 20-minute look be useful before those programs ramp up?",
                "Quick follow-up on OEM EDI onboarding",
                "Hi Dana,\n\nSharing one quick concrete example: our EDI agents recently mapped a new trading partner spec and caught bad order lines before they hit SAP, keeping the team in control of every approval rule.\n\nWould a 20-minute look still be helpful as your OEM programs ramp up?",
                "Hi Dana, I saw Northfield is scaling EDI for new OEM programs. I work on AI agents for EDI and SAP order automation at Teqtron. I'd be glad to connect and compare notes."
        );

        created += createDemoPackage(
                "Halvorsen Industrial", "halvorsenindustrial.example", OfferLine.PLM_SERVICES,
                87, 34, 31, 22, "US", "Discrete Manufacturing",
                "Job Posting", "Hiring an 'Agile PLM administrator with Oracle Cloud PLM exposure'",
                "https://careers.halvorsenindustrial.example/agile-plm-admin",
                "Marcus", "Lind", "marcus.lind@halvorsenindustrial.example", "PLM Program Manager",
                "https://linkedin.com/in/marcus-lind-example",
                "Agile PLM to Oracle Cloud PLM, without the data surprises",
                "Hi Marcus,\n\nYour Agile admin opening mentions Oracle Cloud PLM, so a move may be on the roadmap. The hard part is rarely the new system. It is the item, BOM, and change-history data—and the ERP integrations nobody documented. Teqtron has delivered Agile PLM work, including integration connectors, and helps teams plan that cutover.\n\nWould a short call to compare your plan with what we have seen go wrong be useful?",
                "Agile PLM cutover & ERP connectors",
                "Hi Marcus,\n\nFollowing up briefly—Teqtron has built a Boomi connector for Agile PLM and supported teams moving item, BOM, and change history into Oracle Cloud PLM cleanly.\n\nHappy to compare notes for 15 minutes if a cutover is on your 2026 roadmap.",
                "Hi Marcus, noticed Halvorsen's Agile PLM role mentions Oracle Cloud PLM. I work on PLM migrations and Agile connectors at Teqtron—would be glad to connect and compare notes."
        );

        created += createDemoPackage(
                "Varden Motion", "vardenmotion.example", OfferLine.INTEGRATION_MIDDLEWARE,
                78, 30, 28, 20, "CA", "Industrial Motion & Drives",
                "Migration Signal", "SAP PI/PO retirement initiative and open SAP Integration Suite (CPI) architect role",
                "https://careers.vardenmotion.example/sap-cpi-architect",
                "Priya", "Nair", "priya.nair@vardenmotion.example", "Enterprise Integration Lead",
                "https://linkedin.com/in/priya-nair-example",
                "Moving inbound order flows off SAP PI/PO to CPI",
                "Hi Priya,\n\nI saw Varden Motion is hiring for SAP Integration Suite as SAP PI/PO retirement approaches. Moving high-volume order interfaces cleanly across multiple ERPs is usually where timelines slip. Teqtron has delivered Boomi and SAP Cloud Integration (CPI) builds, including inbound order flows on CPI.\n\nWould a brief walkthrough of how we structure PI/PO-to-CPI migrations be useful?",
                "PI/PO to SAP CPI migration notes",
                "Hi Priya,\n\nQuick follow-up—if your team is scoping inbound order flows on SAP CPI or Boomi alongside PI/PO retirement, we can share the patterns we've delivered.\n\nOpen to a 15-minute call next week?",
                "Hi Priya, saw Varden Motion is building out SAP CPI ahead of PI/PO retirement. I work on Boomi and SAP Cloud Integration builds at Teqtron—glad to connect."
        );

        created += createDemoPackage(
                "Oakridge Devices", "oakridgedevices.example", OfferLine.AGENTIC_AI_PLM_ERP,
                74, 29, 25, 20, "US", "Configure-to-Order Medical & Industrial Devices",
                "AI & PLM Initiative", "Teamcenter upgrade and executive commentary on configure-to-order variant complexity",
                "https://news.oakridgedevices.example/teamcenter-upgrade",
                "Evan", "Brooks", "evan.brooks@oakridgedevices.example", "VP Digital Transformation & PLM",
                "https://linkedin.com/in/evan-brooks-example",
                "Variant configuration rules on Teamcenter",
                "Hi Evan,\n\nI noticed Oakridge's Teamcenter upgrade and focus on configure-to-order complexity. Keeping variant rules current across thousands of option combinations is usually where orders break. At Teqtron we are building rule and configuration agents on Teamcenter that translate plain-English engineering rules and validate new variants before manufacturing, with engineers approving every rule.\n\nWould you be open to a 20-minute look?",
                "Teamcenter variant rule agents",
                "Hi Evan,\n\nFollowing up on Teamcenter variant configuration—our in-build agents keep engineers in the approval loop while catching invalid combinations before manufacturing.\n\nWorth a brief chat to compare how Oakridge handles variant rules?",
                "Hi Evan, saw Oakridge's Teamcenter upgrade news. We are building variant-configuration AI agents on Teamcenter at Teqtron—would be glad to connect and swap notes."
        );

        // Weekly LinkedIn Post Draft (Page 4 example)
        if (draftRepo.findByChannelOrderByCreatedAtDesc(DraftChannel.LINKEDIN_POST).isEmpty()) {
            OutreachDraft post = new OutreachDraft();
            post.setOfferLine(OfferLine.AGENTIC_AI_PLM_ERP);
            post.setChannel(DraftChannel.LINKEDIN_POST);
            post.setTargetPersonaOrAuthor("Teqtron Company Page");
            post.setSubject("Variant configuration & Agentic AI for Siemens Teamcenter");
            String postBody = """
                    Variant configuration is where PLM gets painful: thousands of option combinations, rules that live in someone's head, and orders that fail because one combination was never valid.

                    We are building two agents on Siemens Teamcenter. One turns plain-English engineering rules into configuration rules. The other checks every new variant against them before it reaches manufacturing. Engineers approve every rule.

                    If you own product configuration at a configure-to-order manufacturer, we would like to hear how you handle it today.""";
            post.setBody(postBody);
            post.setOriginalSubject(post.getSubject());
            post.setOriginalBody(postBody);
            post.setTriggerCitation("Weekly thought leadership post (Agentic AI for PLM)");
            post.setStatus(DraftStatus.PENDING_REVIEW);
            draftRepo.save(post);
            created++;
        }

        if (runLogRepo.count() == 0) {
            DailyRunLog runLog = new DailyRunLog();
            runLog.setRunType("DAILY_PIPELINE");
            runLog.setAccountsScanned(180);
            runLog.setAccountsQualified(4);
            runLog.setAccountsDroppedDnc(14);
            runLog.setAccountsDroppedGeo(22);
            runLog.setDraftsCreated(created);
            runLog.setStatus("COMPLETED");
            runLog.setSummary("Illustrative pilot demo seed loaded (Northfield, Halvorsen, Varden, Oakridge + weekly LinkedIn post).");
            runLog.setCompletedAt(java.time.LocalDateTime.now());
            runLogRepo.save(runLog);
        }

        return created;
    }

    private int createDemoPackage(
            String company, String domain, OfferLine line,
            int totalScore, int fit, int intent, int timing,
            String country, String industry,
            String triggerType, String whyNow, String sourceLink,
            String first, String last, String email, String role, String linkedinUrl,
            String email1Subj, String email1Body,
            String email2Subj, String email2Body,
            String linkedinNote) {

        Account acc = accountRepo.findByDomainIgnoreCase(domain).orElseGet(() -> {
            Account a = new Account();
            a.setCompanyName(company);
            a.setDomain(domain);
            a.setOfferLine(line);
            a.setFitScore(fit);
            a.setIntentScore(intent);
            a.setTimingScore(timing);
            a.setIcpScore(totalScore);
            a.setCountry(country);
            a.setIndustry(industry);
            a.setStatus(AccountStatus.DRAFTED);
            a.setOwner("darshan");
            a.setScoreRationale("Strong ICP fit (" + fit + "/40), verified buying intent (" + intent + "/35), timely trigger (" + timing + "/25).");
            return accountRepo.save(a);
        });

        if (!draftRepo.findByAccountIdOrderByCreatedAtDesc(acc.getId()).isEmpty()) {
            return 0;
        }

        if (signalRepo.findByAccountIdOrderByDateFoundDesc(acc.getId()).isEmpty()) {
            Signal sig = new Signal();
            sig.setAccount(acc);
            sig.setOfferLine(line);
            sig.setTriggerType(triggerType);
            sig.setSummary(whyNow);
            sig.setSourceLink(sourceLink);
            sig.setDateFound(LocalDate.now());
            signalRepo.save(sig);
        }

        Account finalAcc = acc;
        Contact contact = contactRepo.findByEmailIgnoreCase(email).orElseGet(() -> {
            Contact c = new Contact();
            c.setAccount(finalAcc);
            c.setFirstName(first);
            c.setLastName(last);
            c.setEmail(email);
            c.setRoleTitle(role);
            c.setLinkedinUrl(linkedinUrl);
            c.setCountry(country);
            c.setSource("Apollo");
            return contactRepo.save(c);
        });

        AccountBrief brief = briefRepo.findFirstByAccountIdOrderByCreatedAtDesc(acc.getId()).orElseGet(() -> {
            AccountBrief b = new AccountBrief();
            b.setAccount(finalAcc);
            b.setChosenOfferLine(line);
            b.setWhyNow(whyNow);
            b.setTriggerSourceLink(sourceLink);
            b.setLikelyPain("Scaling delivery & integrations without adding manual bottlenecks or risking cutover failures.");
            b.setResearchSummary(company + " (" + industry + ", " + country + ") shows an active trigger matching Teqtron's " + line.getDisplayName() + " offer line.");
            b.setCitedProofPoints("Grounded in approved Teqtron Knowledge Base claims for " + line.getDisplayName());
            b.setRecommendedContactsSummary(contact.getFullName() + " — " + role + " (" + email + ")");
            return briefRepo.save(b);
        });

        String seqId = UUID.randomUUID().toString();

        OutreachDraft touch1 = new OutreachDraft();
        touch1.setAccount(acc);
        touch1.setBrief(brief);
        touch1.setContact(contact);
        touch1.setOfferLine(line);
        touch1.setChannel(DraftChannel.EMAIL_TOUCH_1);
        touch1.setSequenceGroupId(seqId);
        touch1.setSubject(email1Subj);
        touch1.setBody(email1Body);
        touch1.setOriginalSubject(email1Subj);
        touch1.setOriginalBody(email1Body);
        touch1.setTriggerCitation(whyNow);
        touch1.setTriggerSourceLink(sourceLink);
        touch1.setStatus(DraftStatus.PENDING_REVIEW);
        draftRepo.save(touch1);

        OutreachDraft touch2 = new OutreachDraft();
        touch2.setAccount(acc);
        touch2.setBrief(brief);
        touch2.setContact(contact);
        touch2.setOfferLine(line);
        touch2.setChannel(DraftChannel.EMAIL_TOUCH_2);
        touch2.setSequenceGroupId(seqId);
        touch2.setSubject(email2Subj);
        touch2.setBody(email2Body);
        touch2.setOriginalSubject(email2Subj);
        touch2.setOriginalBody(email2Body);
        touch2.setTriggerCitation(whyNow);
        touch2.setTriggerSourceLink(sourceLink);
        touch2.setStatus(DraftStatus.SCHEDULED_FOLLOWUP);
        touch2.setScheduledForDate(LocalDate.now().plusDays(4));
        draftRepo.save(touch2);

        OutreachDraft liNote = new OutreachDraft();
        liNote.setAccount(acc);
        liNote.setBrief(brief);
        liNote.setContact(contact);
        liNote.setOfferLine(line);
        liNote.setChannel(DraftChannel.LINKEDIN_NOTE);
        liNote.setSequenceGroupId(seqId);
        liNote.setSubject("LinkedIn Note");
        liNote.setBody(linkedinNote);
        liNote.setOriginalSubject("LinkedIn Note");
        liNote.setOriginalBody(linkedinNote);
        liNote.setTriggerCitation(whyNow);
        liNote.setTriggerSourceLink(sourceLink);
        liNote.setStatus(DraftStatus.PENDING_REVIEW);
        draftRepo.save(liNote);

        return 3;
    }

    private KnowledgeItem kb(OfferLine line, KnowledgeType type, String title, String content, String sourceRef) {
        KnowledgeItem item = new KnowledgeItem();
        item.setOfferLine(line);
        item.setType(type);
        item.setTitle(title);
        item.setContent(content);
        item.setSourceRef(sourceRef);
        item.setApprovedByLead("darshan");
        return item;
    }
}
