package com.arunmano.opspilot.tools;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MemoryConfig {

    /**
     * Overrides Spring AI's auto-configured ChatMemory so the window is ours to control.
     * Window = number of MESSAGES (user + assistant), not turns: 20 ≈ last 10 turns.
     * History is re-sent on every LLM round trip, so this value drives prompt cost directly.
     * Evicts oldest first (by age, not importance). Tool results are not stored.
     */
    @Bean
    ChatMemory chatMemory(@Value("${opspilot.memory.max-messages:20}") int maxMessages) {
        return MessageWindowChatMemory.builder()
                .maxMessages(maxMessages)   // in-memory repository: lost on restart, single instance only
                .build();
    }
}