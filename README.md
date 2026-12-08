# ai-101-springboot

Spring Boot 4 chat app with two model providers:

- **Local Llama** through [Ollama](https://ollama.com): the default, free per call
- **Claude** through the official [Anthropic Java SDK](https://github.com/anthropics/anthropic-sdk-java):
  used only when the URL names it, billed per call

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

Request body: `{"message": "..."}`. Responses include `model`, so you can always see which model answered:

```json
{"model":"llama3.1:8b","reply":"..."}
{"model":"llama3.1:8b","reply":"...","toolCalls":[{"name":"calculate","input":{...},"output":"...","error":false}]}
```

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

Base package `com.example.ai101`. Each model's code is in its own package:

| Package / class | Role |
|---|---|
| `Ai101Application` | Spring Boot entry point |
| `api/ChatApi` | Request/response records shared by both models |
| `api/ApiExceptionHandler` | Common errors (400, 422) |
| `claude/ClaudeController` | `/api/claude/...` |
| `claude/ClaudeChatService` | Claude, one call, no tools |
| `claude/ClaudeToolChatService` | Claude tool-use loop |
| `claude/ClaudeConfig` | Anthropic SDK client |
| `claude/ClaudeExceptionHandler` | Claude API errors (401, 429, 5xx) |
| `llama/LlamaController` | `/api/chat`, `/api/tools/chat`, `/api/llama/...` |
| `llama/LlamaChatService` | Llama, one call, no tools |
| `llama/LlamaToolChatService` | Llama tool-use loop |
| `llama/OllamaClient`, `llama/OllamaConfig` | HTTP client for Ollama's `/api/chat`, no SDK needed |
| `llama/OllamaExceptionHandler` | Ollama errors (503 not running, 404 model missing) |
| `tools/*` | Tools, shared by both models |

Both tool loops work the same way. Each sends the conversation with the tool list, runs every tool
the model asks for, sends the results back, and repeats until the model answers. A loop gives up
after `*.max-tool-rounds` round trips. Only the message format differs:

| | Claude | Llama (Ollama) |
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

It's picked up automatically and offered to both providers. `definition()` builds the Claude format
(strict mode: every property required, no extra properties) and `llamaDefinition()` builds the Ollama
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

## Tests
```sh
mvn test
```
Free. Ollama and Claude are both replaced with fakes, so no model or network is needed.
`PostmanCollectionSyncTest` also checks that the Postman collections match the endpoints (see [Postman](#postman)).

## License

[MIT](LICENSE)
