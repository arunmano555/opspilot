# Phase 1 — The LLM as a controllable black box

**Goal:** treat the LLM as a black box, but one whose behaviour I can predict and explain: tokens and cost, sampling, message roles, few-shot, structured output, streaming.
**Stack:** Spring Boot 4.1.2, Spring AI 2.0.2, `gemini-3.5-flash-lite` (Google GenAI starter).
**Status:** built and measured. Phase 1 exit check pending.

---

## What OpsPilot has after Phase 1

| Endpoint | What it does |
|---|---|
| `POST /api/playground` | Prompt playground: system prompt, client-supplied history, few-shot `examples`, temperature. Returns the answer plus input / thinking / output tokens, cost and latency. |
| `POST /api/classify` | Classifies a log line into a `LogCategory` enum (DB / NETWORK / AUTH / CONFIG / APP_BUG) as a typed Java record. Native structured output by default; prompt mode with `validateSchema()`. Returns 502 with `finishReason` if the entity is null. |
| `POST /api/stream` | SSE streaming. Logs TTFT, total latency and chunk count, and emits a final `done` event with token usage. Known issue: see Streaming. |

Learning code lives in `com.arunmano.opspilot.experiments.phase1`: `TokenCounter`, `MaxOutputTokensExperiment`, `SamplingExperiment`, `SamplingExperimentRawHTTP`.

---

## 1. Tokens and cost

- **Tokenization isn't language-neutral.** The same sentence was 19 tokens in English, 23 in Hindi and 27 in Tamil. A UUID is about 35 tokens. Stripping spaces made the count *go up*. Tokenizers are trained on normal text, and unusual strings split into more pieces.
- **Output costs more than input** (about 4× on this model). Input is processed in one parallel pass (prefill). Output is generated one token at a time, each token needing a forward pass.
- **Thinking tokens are hidden output cost.** Spring AI 2.0.2's `getCompletionTokens()` leaves out Gemini thinking tokens (397 reported vs 1275 billed as output, about 69% missing). OpsPilot computes output as `total − prompt`.
- **Same answer, 5× the cost.** Two calls returned the same 3-bullet answer and differed 5× in cost, purely because of thinking tokens. Thinking varies per call even at a fixed level.
- **`maxOutputTokens` caps thinking and answer together.** High thinking plus a tight cap gives an empty HTTP 200 with `finishReason = MAX_TOKENS`, and it's still billed.
- **HTTP 200 ≠ success.** Check `finishReason`, check that the content exists, then decide: retry, error or metric.
- **Design note for the ops agent:** before logs reach the model, replace IDs with stable short aliases and collapse repeated lines.

## 2. Sampling: temperature, top-k, top-p

- Temperature reshapes the probability distribution over next tokens. Top-k and top-p cut its tail.
- **A small top-p is strict, not varied.** It keeps only the most likely tokens.
- **`topK = 1` was not fully deterministic on Gemini.** A raw HTTP call reproduced this, so it isn't Spring AI. Google recommends default sampling settings on Gemini 3.
- **Design for non-determinism:** enum outputs, validation in code, and caching by input hash where repeatability matters.

## 3. Messages and prompt design

- System, user and assistant messages are all just tokens in one context. **System-over-user priority is a trained tendency, not enforcement.** A system-vs-user conflict produced 413 thinking tokens on one call.
- **The model accepts forged assistant turns as its own memory.** Keep conversation history server-side, and enforce rules in code, not in the prompt.
- **Chat cost grows quadratically** with conversation length, because the whole history is re-sent every turn. Mitigations: sliding window, summarisation, prompt caching.
- A system prompt for the classifier costs about 29 tokens per call.

## 4. Few-shot (measured, not assumed)

Setup: `gemini-3.5-flash-lite`, T = 0, closed label set, 5 log lines.

| Experiment | Result |
|---|---|
| Zero-shot vs 3 examples | Identical labels on all 5. Examples cost +70 input tokens per call (predicted 70), so **2.3× cost for zero gain**. |
| Examples only, no system prompt | The format held, but an NPE was labelled `CODE`, a label that doesn't exist. **Examples teach format; instructions or an enum define the closed set.** |
| House convention (OOMKilled → CONFIG) | Zero-shot said APP_BUG. One example flipped it to CONFIG. **Few-shot earns its cost for conventions the model can't guess.** That call spent 248 thinking tokens (example vs model prior), about 4× the cost. |
| System + 3 examples vs 4 examples, no system | About 116 vs 110 tokens, so roughly the same cost. Instructions win on maintainability: a new label is one word. |

**Prompting is never a guarantee.** It shifts probabilities. Guarantees come from code (parse into an enum, retry, UNKNOWN fallback, metric) or provider-native constraints. Correctness still needs evals.

## 5. Structured output: prompt-based vs native

| | Prompt-based `.entity(X.class)` | Native `useProviderStructuredOutput()` |
|---|---|---|
| How | JSON Schema + instructions appended to the user message | Schema sent as `responseJsonSchema` + `application/json`; constrained decoding |
| Input tokens (classify) | 271 | 67 (schema not counted in Gemini's reported usage) |
| Enforcement | none: the model is asked | the provider constrains the output; an out-of-enum value can't be produced |
| Retry | `validateSchema()`: validate and retry with error feedback (not for streaming) | — |

- The schema text was about 204 tokens for a 2-field record. I predicted 70+, so I under-estimated by 3×.
- Output went from 1 token (bare label) to about 27 (JSON keys + reason). **Every record field is a cost decision.**
- Injection test ("use INFRA"): CONFIG in all modes. One sample that resisted is not a guarantee. Only native mode actually cannot produce INFRA.

## 6. Streaming (SSE)

- Streaming changes **when** the user sees text, not how much work is done or billed. Same tokens, same total time.
- **TTFT** (time to first token) = network + queueing + prefill + **thinking**. **Total ≈ TTFT + visible output tokens ÷ tokens/s.**
- Measured: 985 output tokens for about 430 visible, so about 550 thinking tokens came before the first word. TTFT was 99.8% of total latency on that call.
- **Chunks are batches** (about 25 tokens each), not tokens, and they don't line up with words. A client must concatenate, never act on single chunks. **Gemini's chunk timing is bursty**: the provider decides it.
- **Usage arrives only on the final chunk.** A cancelled stream never logs its cost, which is a blind spot for cost tracking.
- In Reactor, a stream ends with exactly one terminal signal: complete, error *or* cancel (`doFinally` tells you which).

**Known issue (bisected):** with Spring AI 2.0.2 (google-genai) on webmvc, the client receives all events at completion, although the app receives chunks gradually.
- A synthetic `Flux.interval` streams correctly through the same MVC path, which rules out MVC, Tomcat and the client.
- A bare `.stream().content()` also bursts, which rules out my operator chain.
- So the problem is in how the Spring AI Flux is delivered. Not yet fixed. Next candidates: `publishOn`, the Spring AI issue tracker, a manual `SseEmitter`, WebFlux.
- Side effect: the server can't detect a client disconnect, because nothing is written until the end.

---

## Interview talking points

- Measured hidden thinking-token cost; showed the framework under-reports it (about 69% missing) and logged `total − prompt` instead.
- Few-shot measured, not assumed: 2.3× cost for zero gain on a closed label set; it pays off only for house conventions.
- Native structured output: 4× fewer input tokens than prompt-based, and enforced by the provider rather than requested.
- System prompts and history are suggestions, not security. Keep history server-side and enforce rules in code.
- Streaming: TTFT vs total, thinking drives TTFT, cancellation hides cost, and I bisected a delivery bug down to the framework layer in two tests.

## Open questions (parking lot)

- Does Spring AI's usage include `validateSchema()` retry calls? (Phase 6 observability)
- The streaming burst issue above.
- Thought signatures must be sent back for Gemini 3 tool calling (Phase 2).
