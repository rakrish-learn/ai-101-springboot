# Architecture

How the app is put together: what runs where, what one request does step by step, and which folder
to open for what. The code is in `src/main/java/com/example/ai101/`.

## The big picture

```
  You: Postman / api.http / curl
           │  HTTP + JSON
           ▼
 ┌──────────────────────────── Spring Boot app (localhost:8080) ────────────────────────────┐
 │                                                                                           │
 │  Endpoints:  /api/chat  /api/tools/chat  /api/llama/...  /api/prompts  /api/extract       │
 │              /api/rag/...  /api/compare  /api/models  /api/lab/...  /api/claude/... (PAID)│
 │                                                                                           │
 │  Shared:     api/  conversation/  tools/  trace/  prompts/  extract/  rag/                │
 │                                                                                           │
 │  ┌──────────────────────┐    ┌──────────────────────┐    ┌──────────────────────┐         │
 │  │ openaicompat/        │    │ ollama/              │    │ claude/              │         │
 │  │ GENERATE TEXT        │    │ HOST & INSPECT       │    │ PAID                 │         │
 │  │ chat, tools,         │───▶│ model catalog,       │    │ chat, tools, extract │         │
 │  │ prompts, extract,    │uses│ memory guard (max 2),│    │ through the          │         │
 │  │ compare, embeddings  │    │ lab                  │    │ Anthropic SDK        │         │
 │  └──────────┬───────────┘    └──────────┬───────────┘    └──────────┬───────────┘         │
 └─────────────┼───────────────────────────┼───────────────────────────┼─────────────────────┘
               │ POST /v1/chat/completions │ /api/show  /api/tags      │ HTTPS
               │ POST /v1/embeddings       │ /api/ps    /api/generate  │
               │ (the OpenAI format)       │                           │
               │                           │ /api/chat (lab only)      │
               ▼                           ▼  (Ollama's own format)    ▼
 ┌─────────────────────────────────────────────────────┐   ┌──────────────────────────┐
 │ Ollama (localhost:11434): two doors, one server     │   │ Anthropic's servers      │
 │ On disk: every model you pulled                     │   │ billed per token         │
 │ In memory: at most 2 (models.max-loaded)            │   └──────────────────────────┘
 └─────────────────────────────────────────────────────┘
```

- **"OpenAI-compatible" is a format, not a destination.** The requests go to Ollama on this machine:
  no key, no cost, nothing leaves the computer. The same format is spoken by LM Studio, vLLM,
  llama.cpp and many hosted providers, so `openaicompat/` could reach any of them by changing
  `openaicompat.base-url` (and setting `openaicompat.api-key`).
- **Ollama's own API is used only for what the standard doesn't cover:** model details
  (parameters, quantization, license, capabilities), what's loaded in memory and unloading, and the
  lab's look inside a model (raw token counts, next-token probabilities, the context window, timings).
- **Claude never gets a request unless the path starts with `/api/claude`.** There is no fallback.

## One request, step by step

`POST /api/tools/chat` with `{"message": "What is 37 * 43?", "model": "llama3.2:1b"}`:

```
1. LocalController          checks the input: a message is required (400 otherwise)
2. LocalChatService         checks options (num_ctx → 400) and reasoningEffort; starts a new
                            conversation that keeps llama3.2:1b (or continues one: a different
                            model there → 400)
3. ModelMemoryGuard         GET /api/ps: is llama3.2:1b loaded? If not and 2 are, unload the one
                            used longest ago (keep_alive: 0). Only for a model that is installed.
4. OpenAiCompatClient       POST /v1/chat/completions: the system prompt, the history, the new
                            message, the 2 tool definitions
5. Ollama                   loads the model if needed, runs it, answers:
                            {choices[0].message: {content, tool_calls, reasoning}, usage}
6. Tool loop                the model asked for calculate {"expression": "37 * 43"}:
                            ToolRunner runs it → "1591", sent back as a "tool" message with the
                            call's tool_call_id → step 4 again, until the model answers
                            (at most ollama.max-tool-rounds)
7. LocalChatService         saves the turn in the conversation, without the thinking
8. Response                 {"model", "reply", "thinking", "toolCalls", "usage", "seconds",
                             "conversationId"}
```

Plain chat (`/api/chat`) is the same without tools: one model call. Prompt templates, structured
output and the comparison skip the conversation and go straight to step 3. The Claude path has the same
shape: `ClaudeController` → `ClaudeToolChatService` → the Anthropic SDK and `ToolRunner`.

## A RAG question, step by step

`POST /api/rag/ask` with `{"question": "What does models.max-loaded do?"}`, after
`POST /api/rag/index-docs` has cut the docs into chunks and stored one vector per chunk:

```
1. RagService            embeds the question: POST /v1/embeddings (nomic-embed-text, with "search_query: ")
2. InMemoryVectorStore   compares the question's vector with every chunk's vector (cosine similarity)
                         and keeps the best 4
3. RagService            builds the prompt: the instructions (answer only from the sources, cite them),
                         then "[1] README.md > Configuration" + its text, [2] ..., then the question
4. OpenAiCompatClient    POST /v1/chat/completions (llama3.1:8b, temperature 0)
5. RagService            reads the [n] citations out of the answer
6. Response              {"answer", "citations", "sources" (with scores), "model", "usage", "seconds"}
```

Both models are in memory at once: the embedding model and the chat model, which is exactly the
2-model limit.

## Which folder?

| You want to... | Open |
|---|---|
| change how text is generated with local models (chat, tools, the request format) | `openaicompat/` |
| change structured output or the comparison for local models | `openaicompat/` |
| change the model catalog, the memory limit or the lab experiments | `ollama/` (lab: `ollama/lab/`) |
| change anything about Claude | `claude/` |
| add a tool | `tools/` |
| change conversation memory (limits, expiry) | `conversation/` |
| change RAG: chunking, the vector store, retrieval, the answer prompt | `rag/` (embeddings call: `openaicompat/`) |
| change the extraction tasks or the validate-and-retry loop | `extract/` (tasks: `src/main/resources/extract/`) |
| change the prompt templates | `prompts/` (templates: `src/main/resources/prompts/`) |
| change request/response records or common errors | `api/` |
| change the traffic logging | `trace/` |

Rule of thumb: `openaicompat/` uses nothing from `ollama/` except the memory guard. So to point the app
at another OpenAI-compatible server, `openaicompat/` stays as it is; only the catalog, the memory limit
and the lab are Ollama-specific.
