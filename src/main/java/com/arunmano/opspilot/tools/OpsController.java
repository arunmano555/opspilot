package com.arunmano.opspilot.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ops")
public class OpsController {

    private static final Logger log = LoggerFactory.getLogger(OpsController.class);

    public record AskRequest(String question) {}
    public record AskResponse(String answer, Integer promptTokens, Integer outputTokens, long latencyMs) {}

    private final ChatClient chatClient;
    private final OpsTools opsTools;

    public OpsController(ChatClient.Builder builder, OpsTools opsTools) {
        this.chatClient = builder
                .defaultSystem("""
                        You are OpsPilot, an SRE assistant. Use the tools to get live data.
                        Never invent metrics or log lines. If a tool returns UNKNOWN, say so.""")
                .build();
        this.opsTools = opsTools;
    }

    @PostMapping("/ask")
    public AskResponse ask(@RequestBody AskRequest req) {
        long t0 = System.currentTimeMillis();
        ChatResponse resp = chatClient.prompt()
                .user(req.question())
                .tools(opsTools)              // tool definitions sent with the request
                .call()
                .chatResponse();
        long ms = System.currentTimeMillis() - t0;

        Usage u = resp.getMetadata().getUsage();
        Integer prompt = u.getPromptTokens();
        Integer output = u.getTotalTokens() - prompt;   // includes thinking (Phase 1 finding)
        String finish = resp.getResult().getMetadata().getFinishReason();
        log.info("ASK prompt={} output(incl. thinking)={} finish={} latency={}ms", prompt, output, finish, ms);

        log.info("ASK generations={}", resp.getResults().size());
        String answer = resp.getResults().stream()
                .map(g -> g.getOutput().getText())
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.joining());
        return new AskResponse(answer, prompt, output, ms);
    }
}