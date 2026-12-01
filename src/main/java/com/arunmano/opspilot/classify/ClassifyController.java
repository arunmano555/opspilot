package com.arunmano.opspilot.classify;

import com.google.genai.types.GenerateContentResponseUsageMetadata;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/classify")
public class ClassifyController {

    private static final double INPUT_PER_M = 0.10, OUTPUT_PER_M = 0.40;

    private static final String SYSTEM = """
            You classify one application log line for an on-call engineer.
            House rules: if the failing target is the database, it is DB.
            Resource limits (memory, disk, quotas) are CONFIG.
            reason: one short sentence.""";

    private final ChatClient chatClient;

    public ClassifyController(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @PostMapping
    public ClassifyResponse classify(@RequestBody ClassifyRequest req,
                                     @RequestParam(defaultValue = "native") String mode) {
        var call = chatClient.prompt()
                .system(SYSTEM)
                .user(req.logLine())
                .options(GoogleGenAiChatOptions.builder().temperature(0.0))
                .call();

        long start = System.currentTimeMillis();
        ResponseEntity<ChatResponse, LogClassification> re = "native".equals(mode)
                ? call.responseEntity(LogClassification.class, s -> s.useProviderStructuredOutput())
                : call.responseEntity(LogClassification.class, s -> s.validateSchema());
        long latency = System.currentTimeMillis() - start;

        LogClassification result = re.getEntity();
        if (result == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "LLM returned no parseable classification, finishReason="
                            + re.getResponse().getResult().getMetadata().getFinishReason());
        }

        var usage = re.getResponse().getMetadata().getUsage();
        int in = usage.getPromptTokens();
        int out = usage.getTotalTokens() - in;
        int thinking = usage.getNativeUsage() instanceof GenerateContentResponseUsageMetadata m
                ? m.thoughtsTokenCount().orElse(0) : 0;
        double cost = in * INPUT_PER_M / 1e6 + out * OUTPUT_PER_M / 1e6;

        return new ClassifyResponse(re.getEntity(), mode, in, thinking, out, cost, latency);
    }
}
