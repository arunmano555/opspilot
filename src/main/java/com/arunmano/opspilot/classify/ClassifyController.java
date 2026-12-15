package com.arunmano.opspilot.classify;

import com.arunmano.opspilot.usage.LlmPricing;
import com.arunmano.opspilot.usage.LlmUsage;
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

    private static final String SYSTEM = """
            You classify one application log line for an on-call engineer.
            House rules: if the failing target is the database, it is DB.
            Resource limits (memory, disk, quotas) are CONFIG.
            reason: one short sentence.""";

    private final ChatClient chatClient;
    private final LlmPricing pricing;

    public ClassifyController(ChatClient.Builder builder, LlmPricing pricing) {
        this.chatClient = builder.build();
        this.pricing = pricing;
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

        LlmUsage usage = LlmUsage.from(re.getResponse(), pricing);
        int thinking = re.getResponse().getMetadata().getUsage().getNativeUsage()
                instanceof GenerateContentResponseUsageMetadata m
                ? m.thoughtsTokenCount().orElse(0) : 0;

        return new ClassifyResponse(result, mode, usage.promptTokens(), thinking,
                usage.outputTokens(), usage.costInr(), latency);
    }
}
