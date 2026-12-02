package com.arunmano.opspilot.stream;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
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

    public StreamController(ChatClient.Builder builder) {
        this.chatClient = builder.build();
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
            Usage u = last.get().getMetadata().getUsage();
            int prompt = u.getPromptTokens();
            int output = u.getTotalTokens() - prompt;             // includes thinking (your S04 finding)
            String body = "{\"chunks\":%d,\"promptTokens\":%d,\"outputTokens\":%d}"
                    .formatted(chunks.get(), prompt, output);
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