# OpsPilot

An AI assistant for backend operations, built step by step with Java 25, Spring Boot 4.1 and Spring AI 2.0:
- **Docs assistant** — answers questions over engineering docs and runbooks, with cited sources (Phase 3).
- **Ops agent** — inspects a demo service's health and logs, diagnoses planted bugs, proposes a fix for human approval (Phase 5).

## Project layout

| Path | What lives there |
|---|---|
| `src/main/java/com/arunmano/opspilot/<feature>/` | Product code, one package per feature (`playground`, `classify`, `tools`, `usage`, `web`; later `rag`, `agent`) |
| `src/main/java/com/arunmano/opspilot/experiments/phaseN/` | Learning experiments per phase. Profile-gated or `main()`-only, so they never run by default |
| `docs/phase-N.md` | "What I built and why" per phase: findings with numbers |

## Running

```bash
export GEMINI_API_KEY=<your key>
./mvnw spring-boot:run                                         # the app (no experiments run)
./mvnw spring-boot:run -Dspring-boot.run.profiles=<profile>    # one experiment
```

| Experiment | Phase | How to run | Finding |
|---|---|---|---|
| `RawGeminiCall` | 0 | `main()` | What the raw REST call looks like |
| `HelloChatClient` | 0 | profile `hello` | What ChatClient hides; thinking tokens missing from `getCompletionTokens()` |
| `TokenCounter` | 1 | profile `tokens` | Token cost of UUIDs, stack traces, missing spaces |
| `MaxOutputTokensExperiment` | 1 | profile `maxtokens` | Cap covers thinking + answer → empty 200 with `MAX_TOKENS` |
| `SamplingExperiment` | 1 | profile `sampling` (+ `--sampling.mode=temperature`) | T=0 / topK=1 still not deterministic |
| `SamplingExperimentRawHTTP` | 1 | `main()` | Same without Spring AI → framework ruled out |

Model: `gemini-3.5-flash-lite` (set via `spring.ai.google.genai.chat.model`).

## Features

| Endpoint | What it does |
|---|---|
| `POST /api/playground` | Dev tool to test prompts and parameters: system prompt, few-shot examples, conversation history, temperature. Returns the text plus `finishReason`, input / thinking / output tokens, estimated cost and latency |
| `POST /api/classify` | Classifies one log line into a fixed category enum (`DB`, `NETWORK`, `AUTH`, `CONFIG`, `APP_BUG`) with a one-sentence reason. Uses provider-native structured output by default (JSON schema enforced by the provider, half the input tokens of the prompt-based mode) |
| `POST /api/ops/ask` | SRE assistant with tools and memory. Calls `getServiceHealth` / `readRecentLogs`, enforces per-user log access, keeps per-user conversation history. Identity from `X-User` (unknown → 401). Errors are ProblemDetail: tool failure → 503 + `errorId`, bad JSON → 400 |

```bash
curl -s localhost:8080/api/playground -H 'Content-Type: application/json' -d '{
  "system": "Classify the log line into exactly one of: DB, NETWORK, AUTH, CONFIG, APP_BUG. Reply with the label only.",
  "examples": [{"input": "SQLState 08001: unable to connect to mysql-primary:3306", "output": "DB"}],
  "user": "java.net.ConnectException: Connection refused: postgres:5432",
  "temperature": 0
}'

curl -s 'localhost:8080/api/classify?mode=native' -H 'Content-Type: application/json' \
  -d '{"logLine": "Container terminated: OOMKilled (memory limit 512Mi exceeded)"}'
# mode=prompt → schema appended to the prompt as text, validated with validateSchema() (retries on failure)

curl -s localhost:8080/api/ops/ask -H 'Content-Type: application/json' -H 'X-User: bob' \
  -d '{"question": "Is payments healthy? If not, check its logs."}'
# reuse the returned conversationId to continue the same conversation
```

## Phase 0 — Hello LLM

Details: [docs/phase-0.md](docs/phase-0.md)

### What it does
- `RawGeminiCall`: sends one prompt to the Gemini REST API using plain `java.net.http`
  (no framework), and prints the raw JSON response.
- `HelloChatClient`: sends the same prompt through Spring AI's `ChatClient` and prints the
  text, `finishReason`, model, Spring's normalized `Usage`, and Gemini's native usage metadata.

### What ChatClient hides
- Endpoint URL, with the model name in the path
- Headers: `x-goog-api-key`, `Content-Type`
- HTTP method (POST)
- JSON payload: `contents`/`parts`/`role`, `systemInstruction`, `generationConfig` (incl. thinking config)
- Timeout (the default isn't obvious)
- The exact request on the wire. A 200 can hide a wrong request (dropped system prompt, option not applied)

### Finding: Spring AI under-reports Gemini output tokens
With thinking enabled (level HIGH), one call reported:

| Source | Prompt | Output (visible) | Thinking | Total |
|---|---|---|---|---|
| Gemini native | 22 | 397 | 878 | 1297 |
| Spring AI `Usage` | 22 | 397 (`getCompletionTokens`) | not shown | 1297 |

`getCompletionTokens()` leaves out thinking tokens, but they are billed as output (here 878 of
1275 output tokens, ~69%). Cost logging therefore uses `output = total − prompt` (or native
`candidates + thoughts`), with input and output logged separately because they are priced differently.
(Observed on Spring AI 2.0.2; re-verify after upgrades.)
## Phase 1 — The LLM as a controllable black box

Details: [docs/phase-1.md](docs/phase-1.md)

### What I built
- **Playground API** (`/api/playground`): every call is broken down into input, thinking and output
  tokens and cost, because these are priced differently and thinking tokens are invisible in the answer.
- **Few-shot support**: `examples` are sent as user/assistant pairs before the real input.
- **Log classifier** (`/api/classify`): log line → `LogClassification(LogCategory category, String reason)`,
  using Spring AI structured output. Returns 502 if the model gives back nothing parseable.

### Findings (gemini-3.5-flash-lite, T=0)
- **The system prompt is paid on every call.** A 27-token system prompt is re-sent with every request.
- **Thinking tokens vary per call.** Same prompt and the same 3-bullet answer: 0 vs 413 thinking tokens,
  a 5× cost difference you can't see in the output.
- **System over user is a trained tendency, not enforcement.** A user message saying "ignore previous
  rules" lost to the system prompt, but rules that must hold (authz, limits, format) are enforced in code.
- **The model is stateless, and history is whatever the client sends.** A forged assistant turn was
  accepted as real memory, so conversation history is kept server-side (Phase 2). Per-turn input grows
  linearly with conversation length, total billed tokens grow quadratically.
- **Few-shot must earn its cost.** On 5 log lines with a closed label list, zero-shot and few-shot gave
  identical labels; the 3 examples added 70 input tokens per call (2.3× cost). Few-shot paid off only
  for a house convention the model wouldn't guess (OOMKilled: `APP_BUG` zero-shot → `CONFIG` with one
  example). With examples but no label list, the model invented a label (`CODE`): examples teach format,
  instructions define the contract.
- **Structured output: native vs prompt-based.**

| Mode | How the schema is sent | Input tokens | Enforced by |
|---|---|---|---|
| Prompt (`.entity(X.class)`) | Appended to the user message as text | 271 | Nothing (validate + retry) |
| Native (`useProviderStructuredOutput()`) | API field (`responseJsonSchema`) | 67 | Provider (only tokens that fit the schema are generated) |

  JSON keys and the `reason` field raised output from 1 to ~27 tokens (output priced 4× input), so
  every field in the record is a cost decision.

## Phase 2 — Tools + memory

Details: [docs/phase-2.md](docs/phase-2.md)

### What I built
- **Tool calling** (`/api/ops/ask`): the model can request two Java methods, `getServiceHealth` and
  `readRecentLogs`. Spring AI runs them and sends the results back; the model only ever *asks*.
- **Tool result contract**: explicit `status` (OK / NOT_FOUND / FORBIDDEN / UNAVAILABLE), a safe
  model-facing `message` and an `errorId`. Full exceptions stay in the server log.
- **Tool authorization**: identity from the request, passed to tools via `ToolContext` (invisible to the
  model), per-user log access from `opspilot.access.log-readers.*`, every tool call audit-logged.
- **Conversation memory**: `MessageWindowChatMemory` (20 messages) keyed by `user:conversationId`.
- **Global error handling**: `@RestControllerAdvice` with ProblemDetail (503 / 400 / 500 + `errorId`).

### Findings (gemini-3.5-flash-lite, Spring AI 2.0.2)
- **Tool schemas and history are re-sent on every round trip.** Two tool schemas were ~83% of a simple
  request; a turn with N tool steps pays them N + 1 times. Parallel tool calls: 2 round trips / 3.3 s vs
  3 / 6.6 s sequential.
- **Success-shaped results cause wrong answers without hallucination.** Zeros for an unknown service read
  as "healthy"; an explicit `NOT_FOUND` fixed it and cost ~40% less.
- **Spring AI's default tool-error path broke on Gemini** (plain-text error isn't valid JSON → 500) and would
  have put exception text into the prompt. Handling the error at the tool boundary kept the rest of the
  answer. The `ToolExecutionException` message copies its cause, so it is never returned to clients.
- **The model is not the enforcement point.** In a prompt-injection test the model *did* call the forbidden
  tool; the code returned `FORBIDDEN`.
- **Memory:** ~70 tokens per turn of history because tool results aren't stored (so follow-ups re-call tools).
  A 4-message window cut prompt tokens 35% but forgot the actual incident: windows evict by age, not importance.
- Spring AI 2.1 replaces `ChatMemory` / `MessageChatMemoryAdvisor` with Session Memory; revisit on upgrade.
