package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.salesswift.marketing.entity.*;
import com.salesswift.marketing.repository.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Backend-only Gmail API Sender & Inbox Poller (Sections 4, 5, 6, 7):
 * - NEVER exposed as a tool to Claude.
 * - Sends ONLY via warmed secondary-domain inboxes under per-inbox daily caps.
 * - Supports official Gmail REST API (OAuth2 access/refresh tokens) with optional SMTP fallback.
 * - Polls Gmail threads for replies, bounces, and opt-outs and logs them in HubSpot.
 */
@Service
public class GmailSenderService {

    private static final Logger log = LoggerFactory.getLogger(GmailSenderService.class);

    public record SendResult(String sendingInboxEmail, String gmailMessageId, String gmailThreadId) {}

    private final SendingInboxRepository inboxRepo;
    private final SendAndReplyRepository sendRepo;
    private final ContactRepository contactRepo;
    private final AccountRepository accountRepo;
    private final ComplianceService complianceService;
    private final HubSpotSyncService hubSpotSyncService;
    private final JavaMailSender smtpMailSender;
    private final RestClient gmailRestClient;
    private final RestClient oauthRestClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${teqtron.mail.mode:GMAIL_API}")
    private String mailMode;

    @Value("${teqtron.mail.gmail-api.access-token:}")
    private String gmailAccessToken;

    @Value("${teqtron.mail.gmail-api.refresh-token:}")
    private String gmailRefreshToken;

    @Value("${teqtron.mail.gmail-api.client-id:}")
    private String gmailClientId;

    @Value("${teqtron.mail.gmail-api.client-secret:}")
    private String gmailClientSecret;

    @Value("${teqtron.mail.default-sender-email:outreach@teqtron-mail.com}")
    private String defaultSenderEmail;

    @Value("${teqtron.mail.default-sender-name:Teqtron Outreach}")
    private String defaultSenderName;

    public GmailSenderService(
            SendingInboxRepository inboxRepo,
            SendAndReplyRepository sendRepo,
            ContactRepository contactRepo,
            AccountRepository accountRepo,
            ComplianceService complianceService,
            HubSpotSyncService hubSpotSyncService,
            @Autowired(required = false) JavaMailSender smtpMailSender,
            RestClient.Builder builder,
            @Value("${teqtron.mail.gmail-api.base-url:https://gmail.googleapis.com}") String gmailBaseUrl) {
        this.inboxRepo = inboxRepo;
        this.sendRepo = sendRepo;
        this.contactRepo = contactRepo;
        this.accountRepo = accountRepo;
        this.complianceService = complianceService;
        this.hubSpotSyncService = hubSpotSyncService;
        this.smtpMailSender = smtpMailSender;
        this.gmailRestClient = builder.baseUrl(gmailBaseUrl).build();
        this.oauthRestClient = RestClient.builder().baseUrl("https://oauth2.googleapis.com").build();
    }

    /**
     * Picks an active sending inbox that is still below its per-inbox daily cap.
     */
    public SendingInbox selectAvailableInbox() {
        List<SendingInbox> activeInboxes = inboxRepo.findByActiveTrueOrderByIdAsc();
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();

        for (SendingInbox inbox : activeInboxes) {
            long sentToday = sendRepo.countBySendingInboxEmailIgnoreCaseAndSentAtAfter(
                    inbox.getEmailAddress(), startOfDay);
            if (sentToday < inbox.getDailyCap()) {
                return inbox;
            }
        }
        throw new IllegalStateException("Blocked: Daily per-inbox sending cap reached for all active inboxes.");
    }

    public SendResult sendCompliantEmail(Contact contact, String subject, String bodyWithoutFooter) {
        SendingInbox inbox = selectAvailableInbox();
        String senderName = inbox.getDisplayName() != null && !inbox.getDisplayName().isBlank()
                ? inbox.getDisplayName() : defaultSenderName;
        String senderEmail = inbox.getEmailAddress() != null && !inbox.getEmailAddress().isBlank()
                ? inbox.getEmailAddress() : defaultSenderEmail;

        String compliantBody = complianceService.appendCanSpamFooter(bodyWithoutFooter, senderName, contact);

        if ("GMAIL_API".equalsIgnoreCase(mailMode)) {
            String token = resolveGmailAccessToken();
            if (token != null && !token.isBlank()) {
                return sendViaGmailApi(token, senderName, senderEmail, contact.getEmail(), subject, compliantBody);
            }
            if (smtpMailSender != null) {
                log.info("GMAIL_API token not configured; falling back to SMTP for {}", contact.getEmail());
                return sendViaSmtp(senderEmail, contact.getEmail(), subject, compliantBody);
            }
            throw new IllegalStateException("Gmail API credentials (GMAIL_API_ACCESS_TOKEN or refresh token) are not configured.");
        }

        if (smtpMailSender == null) {
            throw new IllegalStateException("SMTP JavaMailSender is not configured.");
        }
        return sendViaSmtp(senderEmail, contact.getEmail(), subject, compliantBody);
    }

    private SendResult sendViaGmailApi(String accessToken, String senderName, String fromEmail,
                                       String toEmail, String subject, String body) {
        String rfc2822 = "From: " + senderName + " <" + fromEmail + ">\r\n"
                + "To: " + toEmail + "\r\n"
                + "Subject: " + subject + "\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                + body;
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(rfc2822.getBytes(StandardCharsets.UTF_8));

        String raw = gmailRestClient.post()
                .uri("/gmail/v1/users/me/messages/send")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("raw", encoded))
                .retrieve()
                .body(String.class);

        try {
            JsonNode root = objectMapper.readTree(raw);
            return new SendResult(fromEmail, root.path("id").asText(""), root.path("threadId").asText(""));
        } catch (Exception ex) {
            log.warn("Gmail API sent email, could not parse response JSON: {}", ex.getMessage());
            return new SendResult(fromEmail, "", "");
        }
    }

    private SendResult sendViaSmtp(String fromEmail, String toEmail, String subject, String body) {
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(fromEmail);
        msg.setTo(toEmail);
        msg.setSubject(subject);
        msg.setText(body);
        smtpMailSender.send(msg);
        return new SendResult(fromEmail, "smtp-" + UUID.randomUUID(), "");
    }

    /**
     * Hourly poller to inspect Gmail threads for replies, bounces, and reply-based opt-outs,
     * keeping HubSpot and local SendAndReply records synchronized (Section 7 Step 7).
     */
    @Scheduled(cron = "${teqtron.schedule.inbox-poll-cron:0 0 * * * *}")
    public int pollGmailThreadsForRepliesAndBounces() {
        String token = resolveGmailAccessToken();
        if (token == null || token.isBlank()) {
            return 0;
        }
        int updated = 0;
        List<SendAndReply> recent = sendRepo.findAllByOrderBySentAtDesc().stream()
                .filter(s -> s.getGmailThreadId() != null && !s.getGmailThreadId().isBlank())
                .filter(s -> !s.isReplied() && !s.isBounced() && !s.isOptedOut())
                .limit(50)
                .toList();

        for (SendAndReply record : recent) {
            try {
                String raw = gmailRestClient.get()
                        .uri("/gmail/v1/users/me/threads/{id}?format=metadata", record.getGmailThreadId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .retrieve()
                        .body(String.class);
                JsonNode messages = objectMapper.readTree(raw).path("messages");
                if (messages.isArray() && messages.size() > 1) {
                    JsonNode latest = messages.get(messages.size() - 1);
                    String snippet = latest.path("snippet").asText("");
                    String lower = snippet.toLowerCase(Locale.ROOT);
                    if (lower.contains("address not found") || lower.contains("delivery incomplete") || lower.contains("undeliverable")) {
                        record.setBounced(true);
                        record.setBounceReason(snippet);
                        hubSpotSyncService.logSendOrReplyNote(record, "EMAIL_BOUNCED");
                    } else if (lower.contains("unsubscribe") || lower.contains("remove me") || lower.contains("opt out")) {
                        record.setOptedOut(true);
                        record.setReplied(true);
                        record.setRepliedAt(LocalDateTime.now());
                        record.setReplySnippet(snippet);
                        contactRepo.findById(record.getContactId()).ifPresent(c -> {
                            c.setOptedOut(true);
                            c.setOptedOutAt(LocalDateTime.now());
                            contactRepo.save(c);
                            complianceService.addOptOutToDnc(c, "gmail-poller");
                            hubSpotSyncService.markContactOptedOut(c);
                        });
                        hubSpotSyncService.logSendOrReplyNote(record, "REPLY_OPT_OUT");
                    } else {
                        record.setReplied(true);
                        record.setRepliedAt(LocalDateTime.now());
                        record.setReplySnippet(snippet);
                        if (record.getAccountId() != null) {
                            accountRepo.findById(record.getAccountId()).ifPresent(a -> {
                                a.setStatus(AccountStatus.REPLIED);
                                accountRepo.save(a);
                            });
                        }
                        hubSpotSyncService.logSendOrReplyNote(record, "EMAIL_REPLIED");
                    }
                    sendRepo.save(record);
                    updated++;
                }
            } catch (Exception ex) {
                log.debug("Thread poll failed for {}: {}", record.getGmailThreadId(), ex.getMessage());
            }
        }
        return updated;
    }

    private String resolveGmailAccessToken() {
        if (gmailAccessToken != null && !gmailAccessToken.isBlank()) {
            return gmailAccessToken.trim();
        }
        if (gmailRefreshToken != null && !gmailRefreshToken.isBlank()
                && gmailClientId != null && !gmailClientId.isBlank()
                && gmailClientSecret != null && !gmailClientSecret.isBlank()) {
            try {
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("client_id", gmailClientId);
                form.add("client_secret", gmailClientSecret);
                form.add("refresh_token", gmailRefreshToken);
                form.add("grant_type", "refresh_token");
                String raw = oauthRestClient.post()
                        .uri("/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(form)
                        .retrieve()
                        .body(String.class);
                return objectMapper.readTree(raw).path("access_token").asText("");
            } catch (Exception ex) {
                log.warn("Failed to refresh Gmail OAuth token: {}", ex.getMessage());
            }
        }
        return "";
    }
}
