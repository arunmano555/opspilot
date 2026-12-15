package com.arunmano.opspilot.usage;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LlmUsageTest {

    private static final LlmPricing PRICING = new LlmPricing(10.0, 40.0);

    @Test
    void outputIsTotalMinusPromptSoThinkingTokensAreCounted() {
        // 100 prompt, 50 visible completion, 400 total → 250 thinking tokens hidden from completion
        var response = new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(100, 50, 400)).build());

        LlmUsage usage = LlmUsage.from(response, PRICING);

        assertEquals(100, usage.promptTokens());
        assertEquals(300, usage.outputTokens());
        assertEquals(100 * 10.0 / 1e6 + 300 * 40.0 / 1e6, usage.costInr(), 1e-12);
    }
}
