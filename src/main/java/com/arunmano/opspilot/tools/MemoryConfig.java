package com.arunmano.opspilot.tools;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MemoryConfig {

    /** Overrides Spring AI's auto-configured ChatMemory (default window 20) so we control the window. */
    @Bean
    ChatMemory chatMemory(@Value("${opspilot.memory.max-messages:100}") int maxMessages) {
        return MessageWindowChatMemory.builder()
                .maxMessages(maxMessages)   // in-memory repository by default
                .build();
    }
}
