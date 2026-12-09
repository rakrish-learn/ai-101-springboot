# ai-101-springboot

[![build](https://github.com/rakrish-learn/ai-101-springboot/actions/workflows/build.yml/badge.svg)](https://github.com/rakrish-learn/ai-101-springboot/actions/workflows/build.yml)

Spring Boot 4 chat app with two model providers:

- **Local Llama** through [Ollama](https://ollama.com): the default, free per call
- **Claude** through the official [Anthropic Java SDK](https://github.com/anthropics/anthropic-sdk-java):
  used only when the URL names it, billed per call

This project is a step-by-step way to learn AI engineering:
- **[docs/ROADMAP.md](docs/ROADMAP.md):** the plan, step by step, with status
- **[docs/concepts.md](docs/concepts.md):** learning notes for each concept, with Python equivalents
- **[docs/OLLAMA.md](docs/OLLAMA.md):** installing, running and managing local models

## Endpoints

The model is chosen by the URL path:

| Path | Model | Tools | Cost |
|---|---|---|---|
| `POST /api/chat` | Llama (default) | no | free |
| `POST /api/tools/chat` | Llama (default) | yes | free |
| `POST /api/llama/chat` | Llama | no | free |
| `POST /api/llama/tools/chat` | Llama | yes | free |
| `POST /api/claude/chat` | Claude | no | **paid** |
| `POST /api/claude/tools/chat` | Claude | yes | **paid** |
| `GET` / `DELETE /api/llama/conversations/{id}` | - | - | free |
| `DELETE /api/llama/conversations` (all) | - | - | free |
| `GET` / `DELETE /api/claude/conversations/{id}` | - | - | free (no Claude call) |
| `DELETE /api/claude/conversations` (all) | - | - | free (no Claude call) |

Request body: `{"message": "...", "conversationId": "..."}`, where `conversationId` is optional (see
[Conversation memory](#conversation-memory)). Responses include `model`, so you can always see which
model answered, and the `conversationId` to continue with:

```json
{"model":"llama3.1:8b","reply":"...","conversationId":"546490cd-..."}
{"model":"llama3.1:8b","reply":"...","toolCalls":[{"name":"calculate","input":{...},"output":"...","error":false}],"conversationId":"..."}
```

Errors: **400** bad input or a conversation used on the wrong endpoint, **404** unknown or expired
conversation, **409** conversation busy with another request, **422** model refused or the tool loop
gave up.

If Ollama isn't running, Llama endpoints return **503**. They never fall back to Claude.

## Requirements
- Java 21+
- Maven 3.9+
- Ollama, for the Llama endpoints:
  ```sh
  brew install ollama
  ollama serve                 # or: brew services start ollama  (starts at login)
  ollama pull llama3.1:8b      # ~4.9 GB, once
  ```
  What each step does, how to check Ollama is running, other models and troubleshooting:
  [docs/OLLAMA.md](docs/OLLAMA.md). Note that a hand-started `ollama serve` stops when you log out or
  restart.
- Claude credentials, only for `/api/claude/...`:
  ```sh
  ant auth login            # browser sign-in, or:
  export ANTHROPIC_API_KEY=sk-ant-...
  ```
  An `export` in a terminal doesn't reach apps started from the IDE. There, add `ANTHROPIC_API_KEY`
  under **Environment variables** in the run configuration.

## Run
```sh
mvn spring-boot:run
```

From the IDE, run the main class `com.example.ai101.Ai101Application`. An older run configuration
named `ClaudeApplication` points at a class that no longer exists: delete it under
**Run → Edit Configurations…**.

The app listens on `localhost:8080` only (see [Configuration](#configuration)).

```sh
curl -s localhost:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"Give me one fun fact about the JVM."}'

curl -s localhost:8080/api/tools/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"What day is it in Tokyo, and what is 1234.5 * 6789 / 3?"}'
```

## Conversation memory

The model remembers nothing between calls. "Memory" means the app stores each conversation and sends
**the whole history with every request**. That's also why long conversations get slower and, on
Claude, more expensive: every earlier message is sent and counted as input tokens again.

1. Send a message without `conversationId`. A new conversation starts, and the response includes its id.
2. Send the next message with that `conversationId`. The model now sees the earlier turns.

```sh
curl -s localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"message":"My name is Sam. Please remember it."}'
# {"model":"llama3.1:8b","reply":"I'll remember it...","conversationId":"546490cd-..."}

curl -s localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"message":"What is my name?","conversationId":"546490cd-..."}'
# {"model":"llama3.1:8b","reply":"Your name is Sam!","conversationId":"546490cd-..."}
```

In the log you can watch the history grow: turn 1 sends 1 message (19 input tokens), turn 2 sends 3
messages (53 input tokens).

**See exactly what the model will get next turn:** `GET /api/llama/conversations/{id}` (or
`/api/claude/...`). `DELETE` the same path to forget a conversation, or
`DELETE /api/llama/conversations` (or `/api/claude/conversations`) to forget all of them at once. It
returns `{"deleted": n}`. A request still running at that moment finishes normally, but its turn isn't kept.

Rules:
- **Separate per provider and endpoint.** A conversation started on `/api/chat` continues only on
  `/api/chat` (or its alias `/api/llama/chat`). Using it on the tools endpoint returns 400, because
  Claude rejects tool history when no tools are offered.
- **History limit:** the last `conversation.max-messages` messages are kept. History is only cut
  before a message you typed, so a tool request and its result always stay together.
- **Failed turns aren't saved.** If the model errors or the tool loop gives up, the history stays as it
  was before that turn.
- **One request at a time per conversation.** A second request while the first is still running gets
  **409**, rather than both overwriting each other's history.
- **In memory only.** Conversations disappear after `conversation.idle-timeout` without use, or when
  the app restarts. Storing them in Redis or a database is a later topic; the code depends on the
  `ConversationStore` interface, so only a new implementation would be needed.

## Seeing what's sent to the model

Every call to a model is logged to the console (the IDE's Run window), step by step. One
`/api/tools/chat` request looks like this (timestamps and prefixes shortened):

```
INFO  req-61c4 → POST /api/tools/chat
INFO  req-61c4 user: "What is 6 * 7?"
INFO  req-61c4 round 1
INFO  req-61c4 → ollama llama3.1:8b: 1 message(s), tools [calculate, get_current_time]
DEBUG req-61c4 ollama request JSON:   { ...exact JSON sent... }
DEBUG req-61c4 ollama response JSON:  { ...exact JSON received... }
INFO  req-61c4 ← ollama: tool call(s) [calculate {expression=6 * 7}] (tokens in 306 (305 from cache) / out 19, 0.5 s)
INFO  req-61c4 tool calculate {expression=6 * 7} → 42
INFO  req-61c4 round 2
INFO  req-61c4 → ollama llama3.1:8b: 3 message(s), tools [calculate, get_current_time]
INFO  req-61c4 ← ollama: answer "The result of 6 * 7 is 42." (tokens in 94 (93 from cache) / out 13, 0.3 s)
INFO  req-61c4 ← 200 in 0.8 s, 2 model call(s), 1 tool call(s)
```

How to read it:
- **`req-61c4`** groups the lines of one request, even when several requests run at once.
- **`→` / `←`** mark what goes to the model and what comes back.
- **Rounds** are the tool loop. In round 1 the model asks for a tool instead of answering. The app runs
  the tool, adds the result to the conversation (now 3 messages), and asks again.
- **Tokens in / out** are Ollama's own statistics (`prompt_eval_count` and `eval_count` in the response
  JSON). The app sends the whole conversation *and* the tool definitions on every call, because the model
  remembers nothing between calls. **From cache** (`prompt_eval_cached_count`) is the part of the input
  Ollama reused from an earlier call instead of processing it again, which is why a repeated question
  answers faster. Ollama's docs don't say exactly how it counts once caching is involved. For example,
  round 2 above reports fewer input tokens than round 1 even though it sends more, so treat these numbers
  as Ollama's statistics, not an exact prompt size. Claude reports `input_tokens` / `output_tokens`,
  which is what it bills by.
- **The first call after a pause is slower:** Ollama has to load the model into memory first (`load_duration`
  in the response JSON).

Settings in `application.properties`:

| Setting | Effect |
|---|---|
| `logging.level.ai.trace=DEBUG` | Summary lines plus the full request/response JSON (default) |
| `logging.level.ai.trace=INFO` | Summary lines only |
| `logging.level.ai.trace=OFF` | No model traffic logging |
| `ai.trace.max-json-chars=2000` | Cut each logged JSON to 2000 characters (`0` = no limit) |

Claude calls are logged the same way (`→ claude` / `←`, with `stop_reason` and token usage). For the
raw HTTP traffic, set the environment variable `ANTHROPIC_LOG=debug` in the run configuration. The SDK
then prints every request and response and hides the API key.

Logs contain your prompts and the model's answers. They're only printed to the console, not saved to
files. API keys are never logged.

## Postman

Import both files into Postman (**Import** → pick the file). Each request has tests, so the
Collection Runner shows pass/fail.

| File | Contents | Cost |
|---|---|---|
| `ai-101-springboot.postman_collection.json` | Llama endpoints, plus the empty-message 400 check | free |
| `ai-101-springboot-claude-PAID.postman_collection.json` | Claude endpoints | **paid**, every request is billed |

The Claude requests are in their own collection, so running the free one can never call Claude.
Both use a `baseUrl` variable (default `http://localhost:8080`).

`PostmanCollectionSyncTest` keeps them current. `mvn test` fails if:
- an endpoint has no Postman request
- a request points at an endpoint that no longer exists
- a Claude request is in the free collection

When you add, rename or remove an endpoint, update the collection (and `api.http`).

## How the code is organized

Base package `com.example.ai101`. One package per provider, plus packages shared by both:

```
com.example.ai101
├── api/            request/response records, answers, common errors      (shared)
├── conversation/   conversation memory: store interface + in-memory store  (shared)
├── tools/          the tools, and ToolRunner that runs them                (shared)
├── trace/          model traffic logging, request ids                      (shared)
├── ollama/         local models through Ollama (the default, free)
└── claude/         Claude through the Anthropic SDK (only on /api/claude, paid)
```

### How a request flows

```
POST /api/tools/chat
  → OllamaController            reads the JSON body
  → OllamaToolChatService       loads the conversation, runs the tool loop, saves the conversation
      → OllamaClient            one HTTP call per round:  POST http://localhost:11434/api/chat
      → ToolRunner              runs each tool the model asks for
  ← {"model", "reply", "toolCalls", "conversationId"}
```

The Claude path is the same shape: `ClaudeController` → `ClaudeToolChatService` → Anthropic SDK and
`ToolRunner`. Plain chat (`/api/chat`) skips the tools: one model call per request.

### Classes

| Package / class | Role |
|---|---|
| `Ai101Application` | Spring Boot entry point |
| `api/ChatApi` | HTTP request/response records, shared by both providers |
| `api/ChatAnswer`, `api/ToolAnswer` | What the chat services return to the controllers |
| `api/ApiExceptionHandler` | Common errors: 400, 404, 409, 422 |
| `ollama/OllamaController` | `/api/chat`, `/api/tools/chat`, `/api/llama/...` (the URLs keep "llama", the default model) |
| `ollama/OllamaChatService` | Plain chat: one call, no tools |
| `ollama/OllamaToolChatService` | Tool-use loop |
| `ollama/OllamaClient`, `ollama/OllamaConfig` | HTTP client for Ollama's `/api/chat` (no SDK needed), conversation store |
| `ollama/OllamaExceptionHandler` | Ollama errors: 503 not running, 502 model missing |
| `claude/ClaudeController` | `/api/claude/...` |
| `claude/ClaudeChatService` | Plain chat: one call, no tools |
| `claude/ClaudeToolChatService` | Tool-use loop |
| `claude/ClaudeConfig` | Anthropic SDK client, conversation store |
| `claude/ClaudeExceptionHandler` | Claude API errors: bad API key → 502, rate limited → 429, other API errors → 502 |
| `claude/ClaudeTrace`, `claude/ClaudeReplies` | Claude traffic logging; reading reply text |
| `conversation/ConversationStore` | Interface: start or continue, save, release, find, delete |
| `conversation/InMemoryConversationStore` | The implementation: limits, trimming, expiry |
| `tools/AgentTool` | Interface every tool implements |
| `tools/ToolRunner` | Runs a requested tool; any problem becomes an error result for the model |
| `tools/CalculatorTool`, `tools/CurrentTimeTool` | The built-in tools |
| `trace/AiTrace`, `trace/RequestTraceFilter` | Model traffic logging, request ids |

Both tool loops work the same way. Each sends the conversation with the tool list, runs every tool
the model asks for, sends the results back, and repeats until the model answers. A loop gives up
after `*.max-tool-rounds` round trips. Only the message format differs:

| | Claude | Ollama |
|---|---|---|
| Model asks for a tool | `stop_reason: "tool_use"` + `tool_use` blocks | `message.tool_calls` |
| Results go back as | `tool_result` blocks in one user message | one `role: "tool"` message per call |

## Tools

Built-in tools (`src/main/java/com/example/ai101/tools`):

| Tool | What it does |
|---|---|
| `get_current_time` | Current date/time in an IANA time zone |
| `calculate` | Evaluates arithmetic: `+ - * / % ^`, parentheses. A leading minus applies after the power, as in math: `-2 ^ 2` = -4, `(-2) ^ 2` = 4 |

### Adding a tool
Create a Spring `@Component` that implements `AgentTool`. Give it:

- `name()`
- `description()`: the model decides when to call the tool from this text
- `properties()`: the input fields, as a JSON-schema map
- `execute(input)`: the code that runs

It's picked up automatically and offered to both providers. `claudeDefinition()` builds the Claude format
(strict mode: every property required, no extra properties) and `ollamaDefinition()` builds the Ollama
format.

Throw `IllegalArgumentException` for bad input. The message goes back to the model as an error
result so it can correct itself.

## Configuration
In `src/main/resources/application.properties`:

- **Server:** `server.port` (8080), `server.address=127.0.0.1`. The app only accepts requests from
  this machine, because the `/api/claude` endpoints are billed and have no login. Remove the line
  only if other machines need access, and add authentication first.

- **Llama:** `ollama.model` (any Ollama model with tool support, e.g. `llama3.1:8b`,
  `llama3.1:70b`), `ollama.base-url`, `ollama.timeout`
- **Claude:** `claude.model`, `claude.max-tokens`
- **Both:** `*.max-tool-rounds`

Limits that protect cost and time (the reason for each value is also in `application.properties`):

| Setting | Value | Why |
|---|---|---|
| `claude.max-tokens` | 2000 | Longest reply per call. Output tokens cost 5× input, so this is the main cost cap. A reply that hits it is cut off (`stop_reason: max_tokens`). |
| `claude.max-tool-rounds` | 3 | Each round is a paid call, plus one final call: at most 4 calls. Claude can ask for several tools in one round, so most questions need 1 round. More usually means it's stuck. |
| `ollama.max-tool-rounds` | 5 | Free, but small local models sometimes repeat a tool call, and each round takes seconds. |
| `conversation.max-messages` | 20 | About 10 question/answer pairs. Every kept message is resent, and on Claude billed, on every turn. |
| `conversation.idle-timeout` | 30m | Long enough to pause and come back; abandoned conversations don't pile up. |
| `conversation.max-conversations` | 1000 | Per provider. Bounds the app's memory use; the least recently used conversation is dropped first. |

Worst case on Haiku with these limits: 4 calls × 2,000 output tokens ≈ $0.004 per request. Normal
requests cost much less. If a loop hits the limit, the request returns **422** with
"Gave up: the model still wanted tools after N tool rounds".
- **Logging:** `logging.level.ai.trace`, `ai.trace.max-json-chars` (see
  [Seeing what's sent to the model](#seeing-whats-sent-to-the-model))

## Tests
```sh
mvn test
```
Free. Ollama and Claude are both replaced with fakes, so no model or network is needed.
The same tests run on GitHub on every push (`.github/workflows/build.yml`); the badge at the top
shows the latest result.
`PostmanCollectionSyncTest` also checks that the Postman collections match the endpoints (see [Postman](#postman)).

## License

[MIT](LICENSE)
