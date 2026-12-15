package com.arunmano.opspilot.usage;

import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;

public record LlmUsage(int promptTokens, int outputTokens, double costInr) {

    public static LlmUsage from(ChatResponse response, LlmPricing pricing) {
        Usage u = response.getMetadata().getUsage();
        int prompt = u.getPromptTokens();
        int output = u.getTotalTokens()- prompt;
        double cost = prompt * pricing.inputPerMillionInr() / 1_000_000
                + output * pricing.outputPerMillionInr() / 1_000_000;
        return new LlmUsage(prompt, output, cost);
    }

    private static int orZero(Integer n) {
        return n == null ? 0 : n;
    }
}
