package com.arunmano.opspilot.usage;

import com.google.genai.types.GenerateContentResponseUsageMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * Token usage and cost for one logical request (Spring AI sums the hidden tool round trips).
 * Fields are null when usage is unknown (no final chunk, cancelled stream, missing metadata):
 * unknown is NOT zero, the call may still have been billed.
 */
public record LlmUsage(Integer promptTokens, Integer outputTokens,
                       Integer thinkingTokens, Double costInr) {

    public static final LlmUsage UNKNOWN = new LlmUsage(null, null, null, null);

    public static LlmUsage from(ChatResponse response, LlmPricing pricing) {
        if (response == null || response.getMetadata() == null) return UNKNOWN;
        Usage u = response.getMetadata().getUsage();
        // A real call always has prompt > 0; 0 means "no usage reported", not "free"
        if (u == null || u.getPromptTokens() == null || u.getTotalTokens() == null
                || u.getPromptTokens() == 0) {
            return UNKNOWN;
        }
        int prompt = u.getPromptTokens();
        int output = u.getTotalTokens() - prompt;        // includes thinking (Phase 1 finding)
        Integer thinking = u.getNativeUsage() instanceof GenerateContentResponseUsageMetadata m
                ? m.thoughtsTokenCount().orElse(0) : null;
        double cost = prompt * pricing.inputPerMillionInr() / 1_000_000
                + output * pricing.outputPerMillionInr() / 1_000_000;
        return new LlmUsage(prompt, output, thinking, cost);
    }

    public boolean known() {
        return promptTokens != null;
    }
}