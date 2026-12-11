package com.salesswift.marketing;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.salesswift.marketing.dto.ApprovalRequest;
import com.salesswift.marketing.dto.RejectRequest;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import com.salesswift.marketing.service.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MarketingAgentApplicationTests {

        @Mock
        private DoNotContactRepository dncRepo;
        @Mock
        private ContactRepository contactRepo;
        @Mock
        private HubSpotSyncService hubSpotSyncService;
        @Mock
        private OutreachDraftRepository draftRepo;
        @Mock
        private DecisionLogRepository decisionRepo;
        @Mock
        private SendAndReplyRepository sendRepo;
        @Mock
        private AccountRepository accountRepo;
        @Mock
        private AgentMemoryRepository memoryRepo;
        @Mock
        private GmailSenderService gmailSenderService;
        @Mock
        private KnowledgeItemRepository knowledgeRepo;
        @Mock
        private ClaudeApiClient claudeClient;
        @Mock
        private LeadService apolloService;
        @Mock
        private SignalRepository signalRepo;
        @Mock
        private AccountBriefRepository briefRepo;
        @Mock
        private OfferLineIcpRepository icpRepo;

        private ComplianceService complianceService;
        private ApprovalDispatchService dispatchService;
        private KnowledgeBaseService knowledgeBaseService;

        @BeforeEach
        void setUp() {
                complianceService = new ComplianceService(
                                dncRepo, contactRepo, hubSpotSyncService,
                                "US,USA,UNITED STATES,CA,CANADA",
                                "Teqtron Inc., 1234 Enterprise Way, Suite 400, Troy, MI 48084, USA",
                                "http://localhost:8080",
                                true);

                dispatchService = new ApprovalDispatchService(
                                draftRepo, decisionRepo, sendRepo, contactRepo, accountRepo,
                                memoryRepo, complianceService, gmailSenderService, hubSpotSyncService);

                knowledgeBaseService = new KnowledgeBaseService(knowledgeRepo);
        }

        @Test
        void gdprPilotRuleAllowsUsAndCanadaAndBlocksEuAndUk() {
                assertThat(complianceService.isCountryAllowedForPilot("US")).isTrue();
                assertThat(complianceService.isCountryAllowedForPilot("Canada")).isTrue();
                assertThat(complianceService.isCountryAllowedForPilot("UK")).isFalse();
                assertThat(complianceService.isCountryAllowedForPilot("Germany")).isFalse();
                assertThat(complianceService.isCountryAllowedForPilot("France")).isFalse();
                assertThat(complianceService.isCountryAllowedForPilot("")).isFalse();
        }

        @Test
        void doNotContactBlocksRestrictedDomainBeforeResearch() {
                when(dncRepo.existsByDomainIgnoreCase("competitor.com")).thenReturn(true);

                var result = complianceService.checkProspectEligibility("Competitor Inc", "competitor.com", null, "US",
                                false);

                assertThat(result.allowed()).isFalse();
                assertThat(result.blockCategory()).isEqualTo("DNC");
        }

        @Test
        void canSpamFooterIncludesSenderPostalAddressAndUnsubscribeLink() {
                Contact contact = new Contact();
                contact.setEmail("dana@northfield.example");
                contact.setUnsubscribeToken("tok-123");

                String body = complianceService.appendCanSpamFooter("Hi Dana, quick note.", "Darshan - Teqtron",
                                contact);

                assertThat(body)
                                .contains("Darshan - Teqtron")
                                .contains("Troy, MI 48084, USA")
                                .contains("http://localhost:8080/api/v1/unsubscribe/tok-123");
        }

        @Test
        void blocksSendingDraftWithoutHumanApproval() {
                OutreachDraft draft = new OutreachDraft();
                draft.setId(1L);
                draft.setChannel(DraftChannel.EMAIL_TOUCH_1);
                draft.setStatus(DraftStatus.PENDING_REVIEW);

                when(draftRepo.findById(1L)).thenReturn(Optional.of(draft));

                assertThatThrownBy(() -> dispatchService.sendApprovedDraft(1L))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("Human approval");

                verifyNoInteractions(gmailSenderService);
        }

        @Test
        void blocksSendingApprovedEmailWhenDryRunModeIsEnabled() {
                OutreachDraft draft = new OutreachDraft();
                draft.setId(2L);
                draft.setChannel(DraftChannel.EMAIL_TOUCH_1);
                draft.setStatus(DraftStatus.APPROVED);
                draft.setApprovedBy("darshan");

                when(draftRepo.findById(2L)).thenReturn(Optional.of(draft));

                assertThatThrownBy(() -> dispatchService.sendApprovedDraft(2L))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("DRY-RUN");

                verifyNoInteractions(gmailSenderService);
        }

        @Test
        void blocksBackendSendingOfLinkedInNote() {
                complianceService.setDryRunMode(false);
                OutreachDraft draft = new OutreachDraft();
                draft.setId(3L);
                draft.setChannel(DraftChannel.LINKEDIN_NOTE);
                draft.setStatus(DraftStatus.APPROVED);
                draft.setApprovedBy("darshan");

                when(draftRepo.findById(3L)).thenReturn(Optional.of(draft));

                assertThatThrownBy(() -> dispatchService.sendApprovedDraft(3L))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("manually");
        }

        @Test
        void approveTracksLightEditSeverityAndLogsDecisionToHubSpot() {
                OutreachDraft draft = new OutreachDraft();
                draft.setId(4L);
                draft.setOfferLine(OfferLine.EDI_SAP_ORDER_AUTOMATION);
                draft.setChannel(DraftChannel.EMAIL_TOUCH_1);
                draft.setSubject("Onboarding new OEM EDI partners into S/4");
                draft.setOriginalSubject("Onboarding new OEM EDI partners into S/4");
                draft.setBody("Hi Dana, I saw Northfield is hiring EDI analysts for new OEM programs. Would a 20-minute look be useful?");
                draft.setOriginalBody(
                                "Hi Dana, I saw Northfield is hiring EDI analysts for new OEM programs. Would a 20-minute look be useful?");

                when(draftRepo.findById(4L)).thenReturn(Optional.of(draft));
                when(draftRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
                when(hubSpotSyncService.logDecisionNote(any(), any())).thenReturn(true);

                var req = new ApprovalRequest(
                                "Onboarding new OEM EDI partners into S/4",
                                "Hi Dana, I saw Northfield is hiring EDI analysts for new OEM programs. Would a 15-minute look be useful?",
                                45,
                                false);
                OutreachDraft approved = dispatchService.approveDraft(4L, req, "edi-lead");

                assertThat(approved.getStatus()).isEqualTo(DraftStatus.APPROVED);
                assertThat(approved.getApprovedBy()).isEqualTo("edi-lead");
                assertThat(approved.getVersion()).isEqualTo(2);
                verify(decisionRepo).save(argThat(d -> d.getEditSeverity() == EditSeverity.LIGHT
                                && "edi-lead".equals(d.getReviewerName())
                                && d.getReviewDurationSeconds() == 45));
        }

        @Test
        void rejectRequiresReasonAndSavesLearningIntoAgentMemory() {
                OutreachDraft draft = new OutreachDraft();
                draft.setId(5L);
                draft.setOfferLine(OfferLine.PLM_SERVICES);
                draft.setChannel(DraftChannel.EMAIL_TOUCH_1);
                draft.setSequenceGroupId("seq-5");

                OutreachDraft followUp = new OutreachDraft();
                followUp.setId(6L);
                followUp.setChannel(DraftChannel.EMAIL_TOUCH_2);
                followUp.setStatus(DraftStatus.SCHEDULED_FOLLOWUP);

                when(draftRepo.findById(5L)).thenReturn(Optional.of(draft));
                when(draftRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
                when(decisionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
                when(draftRepo.findBySequenceGroupIdOrderByChannelAsc("seq-5")).thenReturn(List.of(draft, followUp));

                dispatchService.rejectDraft(5L,
                                new RejectRequest(RejectionReason.WRONG_COMPANY, "Staffing firm, not manufacturer", 30),
                                "plm-lead");

                assertThat(draft.getStatus()).isEqualTo(DraftStatus.REJECTED);
                assertThat(followUp.getStatus()).isEqualTo(DraftStatus.CANCELLED);
                verify(memoryRepo).save(argThat(
                                m -> m.getNote().contains("WRONG_COMPANY") && m.getNote().contains("Staffing firm")));
        }

        @Test
        void knowledgeBaseFlagsUnverifiedQuantitativeClaims() {
                KnowledgeItem approved = new KnowledgeItem();
                approved.setOfferLine(OfferLine.EDI_SAP_ORDER_AUTOMATION);
                approved.setType(KnowledgeType.APPROVED_CLAIM);
                approved.setTitle("EDI Agents");
                approved.setContent(
                                "Teqtron's AI agents map trading partner specs in minutes and validate orders before SAP.");

                when(knowledgeRepo.findByActiveTrueAndOfferLineOrActiveTrueAndOfferLineIsNull(
                                OfferLine.EDI_SAP_ORDER_AUTOMATION))
                                .thenReturn(List.of(approved));

                List<String> flags = knowledgeBaseService.verifyClaimsAgainstKnowledgeBase(
                                OfferLine.EDI_SAP_ORDER_AUTOMATION,
                                "Our agents deliver 95% cost savings with 100% accuracy guaranteed.");

                assertThat(flags).hasSizeGreaterThanOrEqualTo(2);
        }

        @Test
        void researcherRefusesAccountsScoringBelow70() {
                ResearcherAgentService researcher = new ResearcherAgentService(
                                claudeClient, apolloService, knowledgeBaseService, complianceService,
                                hubSpotSyncService,
                                accountRepo, contactRepo, signalRepo, briefRepo, icpRepo);
                // Inject minResearchScore via reflection since unit test doesn't start Spring
                // context
                org.springframework.test.util.ReflectionTestUtils.setField(researcher, "minResearchScore", 70);

                Account lowScore = new Account();
                lowScore.setCompanyName("Low Fit Co");
                lowScore.setIcpScore(64);

                assertThatThrownBy(() -> researcher.researchAccount(lowScore))
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("below research threshold");
        }
}
