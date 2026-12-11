package com.salesswift.marketing.service;

import com.salesswift.marketing.entity.KnowledgeItem;
import com.salesswift.marketing.entity.OfferLine;
import com.salesswift.marketing.repository.KnowledgeItemRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class KnowledgeBaseService {

    // Detects strong quantitative or named-customer claims that MUST exist in the Knowledge Base
    private static final Pattern NUMERIC_CLAIM_PATTERN = Pattern.compile(
            "\\b(\\d{1,3}%|\\$\\d+[\\d,.]*[kKmMbB]?|\\d+x\\s+faster|guaranteed|100%\\s+accuracy|zero\\s+errors)\\b",
            Pattern.CASE_INSENSITIVE);

    private final KnowledgeItemRepository knowledgeRepo;

    public KnowledgeBaseService(KnowledgeItemRepository knowledgeRepo) {
        this.knowledgeRepo = knowledgeRepo;
    }

    public List<KnowledgeItem> getAllActive() {
        return knowledgeRepo.findByActiveTrueOrderByOfferLineAscTypeAsc();
    }

    public List<KnowledgeItem> getForOfferLine(OfferLine offerLine) {
        return knowledgeRepo.findByActiveTrueAndOfferLineOrActiveTrueAndOfferLineIsNull(offerLine);
    }

    public KnowledgeItem save(KnowledgeItem item) {
        return knowledgeRepo.save(item);
    }

    public void deactivate(Long id) {
        knowledgeRepo.findById(id).ifPresent(item -> {
            item.setActive(false);
            knowledgeRepo.save(item);
        });
    }

    public String buildKnowledgeContext(OfferLine offerLine) {
        List<KnowledgeItem> items = getForOfferLine(offerLine);
        if (items.isEmpty()) {
            return "No approved Knowledge Base items found for " + offerLine.getDisplayName();
        }
        return items.stream()
                .map(i -> "[%s | %s] %s: %s".formatted(
                        i.getOfferLine() != null ? i.getOfferLine().getDisplayName() : "ALL TEQTRON",
                        i.getType().name(),
                        i.getTitle(),
                        i.getContent()))
                .collect(Collectors.joining("\n"));
    }

    /**
     * Deterministic safety net for Section 5 ("Claims come from the knowledge base"):
     * scans drafted text for quantitative/guarantee claims not backed by approved Knowledge Base text.
     */
    public List<String> verifyClaimsAgainstKnowledgeBase(OfferLine offerLine, String draftText) {
        List<String> flags = new ArrayList<>();
        if (draftText == null || draftText.isBlank()) {
            return flags;
        }
        String approvedCorpus = getForOfferLine(offerLine).stream()
                .map(i -> (i.getTitle() + " " + i.getContent()).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(" "));

        Matcher matcher = NUMERIC_CLAIM_PATTERN.matcher(draftText);
        while (matcher.find()) {
            String claim = matcher.group(1);
            if (!approvedCorpus.contains(claim.toLowerCase(Locale.ROOT))) {
                String flag = "Unverified quantitative/guarantee claim not in Knowledge Base: \"" + claim + "\"";
                if (!flags.contains(flag)) {
                    flags.add(flag);
                }
            }
        }
        return flags;
    }
}
