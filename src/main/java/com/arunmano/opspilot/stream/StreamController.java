package com.arunmano.opspilot.stream;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.arunmano.opspilot.usage.LlmPricing;
import com.arunmano.opspilot.usage.LlmUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/stream")
public class StreamController {

    private static final Logger log = LoggerFactory.getLogger(StreamController.class);
    private final ChatClient chatClient;
    private final LlmPricing pricing;

    public StreamController(ChatClient.Builder builder, LlmPricing pricing) {
        this.chatClient = builder.build();
        this.pricing = pricing;
    }

    public record StreamRequest(String system, String prompt) {}

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestBody StreamRequest req) {
        long start = System.nanoTime();
        AtomicLong firstTextAt = new AtomicLong(-1);
        AtomicInteger chunks = new AtomicInteger();
        AtomicReference<ChatResponse> last = new AtomicReference<>();

        var spec = chatClient.prompt();
        if (req.system() != null) spec = spec.system(req.system());

        Flux<ServerSentEvent<String>> text = spec.user(req.prompt())
                .stream()
                .chatResponse()                                   // Flux<ChatResponse>, one per chunk
                .doOnNext(r -> { int n = chunks.incrementAndGet(); last.set(r);
                    log.debug("chunk {} at {}ms", n, (System.nanoTime() - start) / 1_000_000);})
                .mapNotNull(r -> r.getResult() == null ? null : r.getResult().getOutput().getText())
                .filter(t -> !t.isEmpty())
                .doOnNext(t -> firstTextAt.compareAndSet(-1, System.nanoTime()))
                .map(t -> ServerSentEvent.builder(t).event("token").build());

        // Runs only after the model stream completes: usage lives on the final chunk(s)
        Mono<ServerSentEvent<String>> done = Mono.fromSupplier(() -> {
            ChatResponse finalChunk = last.get();
            LlmUsage u = finalChunk == null ? LlmUsage.UNKNOWN : LlmUsage.from(finalChunk, pricing);
            if (!u.known()) {
                log.warn("stream usage UNKNOWN (no final chunk or no usage metadata) - call may still be billed");
            } else {
                log.info("stream usage prompt={} output(incl. thinking)={} costInr={}",
                        u.promptTokens(), u.outputTokens(), u.costInr());
            }
            String body = "{\"chunks\":%d,\"promptTokens\":%s,\"outputTokens\":%s,\"costInr\":%s}"
                    .formatted(chunks.get(), u.promptTokens(), u.outputTokens(), u.costInr());
            return ServerSentEvent.builder(body).event("done").build();
        });

        return text.concatWith(done)
                .doOnCancel(() -> log.warn("stream cancelled by client after {} chunks", chunks.get()))
                .doFinally(sig -> log.info("stream {} | ttft={}ms total={}ms chunks={}",
                        sig,
                        firstTextAt.get() < 0 ? -1 : (firstTextAt.get() - start) / 1_000_000,
                        (System.nanoTime() - start) / 1_000_000,
                        chunks.get()));
    }
}