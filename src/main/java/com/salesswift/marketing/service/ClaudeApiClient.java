package com.salesswift.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.salesswift.marketing.entity.ApiCostLog;
import com.salesswift.marketing.repository.ApiCostLogRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Native Anthropic Claude Messages API client implementing Section 4 & Section 6:
 * - Tiered models: strong model (Researcher/Orchestrator/Learning) + fast model (Writer volume drafting)
 * - Built-in Claude tools: web_search, web_fetch, optional code_execution
 * - Native Claude MCP Connector: Apollo MCP & HubSpot MCP (read/search/enrich ONLY)
 * - HARD RULE (Section 5): Claude is NEVER given a send tool.
 * - Tracks token usage & USD cost per call into ApiCostLog (Section 12).
 */
@Service
public class ClaudeApiClient {

    private static final Logger log = LoggerFactory.getLogger(ClaudeApiClient.class);

    public enum ModelTier { STRONG, FAST }

    public record ClaudeOptions(
            ModelTier tier,
            boolean enableWebSearch,
            boolean enableWebFetch,
            boolean enableApolloMcp,
            boolean enableHubSpotMcp,
            boolean enableCodeExecution,
            Long accountId
    ) {}

    public record ClaudeResult(String text, String model, long inputTokens, long outputTokens, double estimatedUsd) {}

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ApiCostLogRepository costLogRepo;

    private final String apiKey;
    private final String apiVersion;
    private final String strongModel;
    private final String fastModel;
    private final int maxTokens;
    private final boolean globalWebSearchEnabled;
    private final boolean globalWebFetchEnabled;
    private final boolean globalCodeExecEnabled;

    private final String apolloMcpUrl;
    private final String apolloMcpToken;
    private final String hubspotMcpUrl;
    private final String hubspotMcpToken;

    public ClaudeApiClient(
            RestClient.Builder builder,
            ApiCostLogRepository costLogRepo,
            @Value("${teqtron.claude.base-url:https://api.anthropic.com}") String baseUrl,
            @Value("${teqtron.claude.api-key:}") String apiKey,
            @Value("${teqtron.claude.api-version:2023-06-01}") String apiVersion,
            @Value("${teqtron.claude.strong-model:claude-sonnet-4-20250514}") String strongModel,
            @Value("${teqtron.claude.fast-model:claude-haiku-4-5-20251001}") String fastModel,
            @Value("${teqtron.claude.max-tokens:4096}") int maxTokens,
            @Value("${teqtron.claude.enable-web-search:true}") boolean globalWebSearchEnabled,
            @Value("${teqtron.claude.enable-web-fetch:true}") boolean globalWebFetchEnabled,
            @Value("${teqtron.claude.enable-code-execution:false}") boolean globalCodeExecEnabled,
            @Value("${teqtron.mcp.apollo.url:}") String apolloMcpUrl,
            @Value("${teqtron.mcp.apollo.token:}") String apolloMcpToken,
            @Value("${teqtron.mcp.hubspot.url:}") String hubspotMcpUrl,
            @Value("${teqtron.mcp.hubspot.token:}") String hubspotMcpToken) {
        this.costLogRepo = costLogRepo;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.apiVersion = apiVersion;
        this.strongModel = strongModel;
        this.fastModel = fastModel;
        this.maxTokens = maxTokens;
        this.globalWebSearchEnabled = globalWebSearchEnabled;
        this.globalWebFetchEnabled = globalWebFetchEnabled;
        this.globalCodeExecEnabled = globalCodeExecEnabled;
        this.apolloMcpUrl = apolloMcpUrl != null ? apolloMcpUrl.trim() : "";
        this.apolloMcpToken = apolloMcpToken != null ? apolloMcpToken.trim() : "";
        this.hubspotMcpUrl = hubspotMcpUrl != null ? hubspotMcpUrl.trim() : "";
        this.hubspotMcpToken = hubspotMcpToken != null ? hubspotMcpToken.trim() : "";

        this.restClient = builder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("anthropic-version", this.apiVersion)
                .build();
    }

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    public ClaudeResult complete(String systemPrompt, String userPrompt, ClaudeOptions options) {
        String model = options.tier() == ModelTier.STRONG ? strongModel : fastModel;
        if (!isConfigured()) {
            throw new IllegalStateException("ANTHROPIC_API_KEY is not configured.");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("max_tokens", maxTokens);
        payload.put("system", systemPrompt);
        payload.put("messages", List.of(Map.of("role", "user", "content", userPrompt)));

        List<Map<String, Object>> tools = new ArrayList<>();
        List<String> betaFlags = new ArrayList<>();

        if (options.enableWebSearch() && globalWebSearchEnabled) {
            tools.add(Map.of("type", "web_search_20250305", "name", "web_search", "max_uses", 5));
        }
        if (options.enableWebFetch() && globalWebFetchEnabled) {
            tools.add(Map.of("type", "web_fetch_20250910", "name", "web_fetch", "max_uses", 5));
            betaFlags.add("web-fetch-2025-09-10");
        }
        if (options.enableCodeExecution() && globalCodeExecEnabled) {
            tools.add(Map.of("type", "code_execution_20250522", "name", "code_execution"));
            betaFlags.add("code-execution-2025-05-22");
        }
        if (!tools.isEmpty()) {
            payload.put("tools", tools);
        }

        // Attach official MCP servers ONLY when configured and explicitly allowed for this narrow sub-agent.
        // NEVER attach Gmail or any sending MCP server.
        List<Map<String, Object>> mcpServers = new ArrayList<>();
        if (options.enableApolloMcp() && !apolloMcpUrl.isBlank()) {
            Map<String, Object> apollo = new LinkedHashMap<>();
            apollo.put("type", "url");
            apollo.put("url", apolloMcpUrl);
            apollo.put("name", "apollo");
            if (!apolloMcpToken.isBlank()) apollo.put("authorization_token", apolloMcpToken);
            mcpServers.add(apollo);
        }
        if (options.enableHubSpotMcp() && !hubspotMcpUrl.isBlank()) {
            Map<String, Object> hubspot = new LinkedHashMap<>();
            hubspot.put("type", "url");
            hubspot.put("url", hubspotMcpUrl);
            hubspot.put("name", "hubspot");
            if (!hubspotMcpToken.isBlank()) hubspot.put("authorization_token", hubspotMcpToken);
            mcpServers.add(hubspot);
        }
        if (!mcpServers.isEmpty()) {
            payload.put("mcp_servers", mcpServers);
            betaFlags.add("mcp-client-2025-04-04");
        }

        RestClient.RequestBodySpec req = restClient.post()
                .uri("/v1/messages")
                .header("x-api-key", apiKey);

        if (!betaFlags.isEmpty()) {
            req = req.header("anthropic-beta", String.join(",", betaFlags));
        }

        String raw = req.body(payload).retrieve().body(String.class);

        try {
            JsonNode root = objectMapper.readTree(raw);
            StringBuilder textOut = new StringBuilder();
            JsonNode content = root.path("content");
            if (content.isArray()) {
                for (JsonNode block : content) {
                    if ("text".equals(block.path("type").asText())) {
                        if (!textOut.isEmpty()) textOut.append("\n");
                        textOut.append(block.path("text").asText(""));
                    }
                }
            }
            long inputTokens = root.path("usage").path("input_tokens").asLong(0);
            long outputTokens = root.path("usage").path("output_tokens").asLong(0);
            double usd = estimateCostUsd(model, inputTokens, outputTokens);

            ApiCostLog cost = new ApiCostLog();
            cost.setProvider("CLAUDE");
            cost.setModelOrEndpoint(model);
            cost.setInputTokens(inputTokens);
            cost.setOutputTokens(outputTokens);
            cost.setEstimatedUsd(usd);
            cost.setAccountId(options.accountId());
            costLogRepo.save(cost);

            return new ClaudeResult(textOut.toString().trim(), model, inputTokens, outputTokens, usd);
        } catch (Exception ex) {
            log.error("Failed to parse Anthropic Claude response: {}", ex.getMessage());
            throw new IllegalStateException("Failed to parse Claude response", ex);
        }
    }

    /**
     * Extracts JSON object/array from a Claude text response (handles optional ```json fences).
     */
    public JsonNode parseJsonResponse(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            throw new IllegalStateException("Empty JSON response from Claude");
        }
        String cleaned = rawText.trim();
        int fenceStart = cleaned.indexOf("```");
        if (fenceStart >= 0) {
            int lineEnd = cleaned.indexOf('\n', fenceStart);
            int fenceEnd = cleaned.lastIndexOf("```");
            if (lineEnd > 0 && fenceEnd > lineEnd) {
                cleaned = cleaned.substring(lineEnd + 1, fenceEnd).trim();
            }
        }
        int firstBrace = cleaned.indexOf('{');
        int firstBracket = cleaned.indexOf('[');
        int start = (firstBrace >= 0 && (firstBracket < 0 || firstBrace < firstBracket)) ? firstBrace : firstBracket;
        if (start > 0) {
            cleaned = cleaned.substring(start);
        }
        int lastBrace = cleaned.lastIndexOf('}');
        int lastBracket = cleaned.lastIndexOf(']');
        int end = Math.max(lastBrace, lastBracket);
        if (end > 0 && end < cleaned.length() - 1) {
            cleaned = cleaned.substring(0, end + 1);
        }
        try {
            return objectMapper.readTree(cleaned);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not parse JSON from Claude output: " + ex.getMessage(), ex);
        }
    }

    private double estimateCostUsd(String model, long inputTokens, long outputTokens) {
        String lower = model.toLowerCase();
        double inputPerMillion = lower.contains("haiku") ? 0.80 : 3.00;
        double outputPerMillion = lower.contains("haiku") ? 4.00 : 15.00;
        return (inputTokens / 1_000_000.0) * inputPerMillion
                + (outputTokens / 1_000_000.0) * outputPerMillion;
    }
}
