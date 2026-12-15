package com.arunmano.opspilot.playground;

import com.arunmano.opspilot.usage.LlmPricing;
import com.arunmano.opspilot.usage.LlmUsage;
import com.google.genai.types.GenerateContentResponseUsageMetadata;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/playground")
public class PlaygroundController {

    private final ChatClient chatClient;
    private final LlmPricing pricing;

    public PlaygroundController(ChatClient.Builder builder, LlmPricing pricing) {
        this.chatClient = builder.build();
        this.pricing = pricing;
    }

    @PostMapping
    public PlaygroundResponse run(@RequestBody PlaygroundRequest req) {
        var spec = chatClient.prompt();
        if (req.system() != null && !req.system().isBlank()) {
            spec = spec.system(req.system());
        }
        List<Message> msgs = new ArrayList<>();
        if (req.examples() != null) {
            for (var ex : req.examples()) {
                msgs.add(new UserMessage(ex.input()));
                msgs.add(new AssistantMessage(ex.output()));
            }
        }
        if (req.history() != null) {
            for (var t : req.history()) {
                msgs.add("assistant".equals(t.role())
                        ? new AssistantMessage(t.text())
                        : new UserMessage(t.text()));
            }
        }
        if (!msgs.isEmpty()) {
            spec = spec.messages(msgs);
        }
        spec = spec.user(req.user());
        if (req.temperature() != null) {
            spec = spec.options(GoogleGenAiChatOptions.builder()
                    .temperature(req.temperature()));
        }

        long start = System.currentTimeMillis();
        ChatResponse response = spec.call().chatResponse();
        long latency = System.currentTimeMillis() - start;

        LlmUsage usage = LlmUsage.from(response, pricing);
        Object nativeUsage = response.getMetadata().getUsage().getNativeUsage();
        int thinking = 0;
        if (nativeUsage instanceof GenerateContentResponseUsageMetadata m) {
            thinking = m.thoughtsTokenCount().orElse(0);
        }

        return new PlaygroundResponse(
                response.getResult().getOutput().getText(),
                response.getResult().getMetadata().getFinishReason(),
                usage.promptTokens(), thinking, usage.outputTokens(), usage.costInr(), latency);
    }
}
