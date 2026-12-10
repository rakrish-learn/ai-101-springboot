# ai-101-springboot

[![build](https://github.com/rakrish-learn/ai-101-springboot/actions/workflows/build.yml/badge.svg)](https://github.com/rakrish-learn/ai-101-springboot/actions/workflows/build.yml)

Spring Boot 4 chat app with two model providers:

- **Local models** through [Ollama](https://ollama.com): the default, free per call. `llama3.1:8b`
  unless a request chooses another installed model. The app talks to them in the OpenAI-compatible
  format, the common standard of model servers.
- **Claude** through the official [Anthropic Java SDK](https://github.com/anthropics/anthropic-sdk-java):
  used only when the URL names it, billed per call

Built so far: chat with conversation memory, tool calling, system prompts, sampling options, prompt
templates, structured output (validated JSON, with retries), an LLM fundamentals lab, several
local models side by side, and RAG (answers from documents, with citations), with every request to the model visible in the log.

This project is a step-by-step way to learn **AI application engineering**:
- **[docs/ROADMAP.md](docs/ROADMAP.md):** the plan, step by step, with status
- **[docs/concepts.md](docs/concepts.md):** learning notes for each concept, with Python equivalents
- **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md):** how the app is put together, with diagrams
- **[docs/OLLAMA.md](docs/OLLAMA.md):** installing, running and managing local models

## Endpoints

The provider is chosen by the URL path: local by default, Claude only when the path says
`/api/claude`. On the local chat endpoints, `"model"` chooses the model.

| Path | Model | Tools | Cost |
|---|---|---|---|
| `POST /api/chat` | local: `llama3.1:8b`, or `"model"` | no | free |
| `POST /api/tools/chat` | local: `llama3.1:8b`, or `"model"` | yes | free |
| `POST /api/llama/chat` | the same as `/api/chat` (the original name) | no | free |
| `POST /api/llama/tools/chat` | the same as `/api/tools/chat` | yes | free |
| `POST /api/claude/chat` | Claude | no | **paid** |
| `POST /api/claude/tools/chat` | Claude | yes | **paid** |
| `GET` / `DELETE /api/llama/conversations/{id}` | - | - | free |
| `DELETE /api/llama/conversations` (all) | - | - | free |
| `GET` / `DELETE /api/claude/conversations/{id}` | - | - | free (no Claude call) |
| `DELETE /api/claude/conversations` (all) | - | - | free (no Claude call) |
| `GET /api/prompts` | - | - | free (lists the templates) |
| `POST /api/prompts/{name}` | `llama3.1:8b` | no | free |
| `GET /api/extract` | - | - | free (lists the tasks and schemas) |
| `POST /api/extract/{task}` | `llama3.1:8b` | no | free |
| `POST /api/claude/extract/{task}` | Claude | no | **paid** (1 to 3 calls) |
| `POST /api/lab/tokens` | local, or `"model"` (+ Claude's token counter) | - | free |
| `POST /api/lab/next-tokens`, `/temperature`, `/context` | local, or `"model"` | no | free |
| `GET /api/lab/model` | local, or `?name=` | - | free |
| `POST /api/rag/index-docs`, `POST` / `GET` / `DELETE /api/rag/documents` | `nomic-embed-text` (embeddings) | - | free |
| `POST /api/rag/search` | `nomic-embed-text` | - | free |
| `POST /api/rag/ask` | `nomic-embed-text` + local: `llama3.1:8b`, or `"model"` | no | free |
| `POST /api/lab/embeddings` | `nomic-embed-text` | - | free |
| `GET /api/models` | - | - | free (lists the installed models) |
| `POST /api/compare` | 1 or 2 local models | no | free |

Request body: `{"message": "...", "conversationId": "...", "system": "...", "options": {...},
"model": "...", "reasoningEffort": "..."}`. Only `message` is required. `conversationId` continues a
conversation (see [Conversation memory](#conversation-memory)); `system` and `options` are explained in
[Prompt engineering](#prompt-engineering); `model` and `reasoningEffort` in
[Multiple models](#multiple-models). On Claude, whose model is fixed, `model` and `reasoningEffort`
return **400**. Responses say which model answered, its thinking (if any), the tokens used, how long
the turn took, and the `conversationId` to continue with:

```json
{"model":"llama3.1:8b","reply":"...","thinking":null,"usage":{"promptTokens":41,"completionTokens":10},"seconds":1.2,"conversationId":"546490cd-..."}
{"model":"llama3.2:1b","reply":"...","thinking":null,"toolCalls":[{"name":"calculate","input":{...},"output":"1591","error":false}],"usage":{...},"seconds":0.4,"conversationId":"..."}
```

Claude's responses are `{"model", "reply", "conversationId"}` (plus `toolCalls`).

Errors: **400** bad input, a conversation used on the wrong endpoint or with a different system prompt
or model, `options`, `model` or `reasoningEffort` sent to Claude, `options.num_ctx` on chat, or a local
model that isn't installed; **404** unknown or expired conversation, unknown prompt template, extraction task or RAG document;
**409** conversation busy with another request; **422** model refused, the tool loop gave up, or no
valid JSON after every attempt.

If Ollama isn't running, the local endpoints return **503**. They never fall back to Claude.

## Requirements
- Java 21+
- Maven 3.9+
- Ollama, for the local endpoints:
  ```sh
  brew install ollama
  ollama serve                 # or: brew services start ollama  (starts at login)
  ollama pull llama3.1:8b      # ~4.9 GB, once
  ollama pull llama3.2:1b      # ~1.3 GB, optional: a small model to compare with
  ollama pull nomic-embed-text # 274 MB, for RAG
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

## Prompt engineering

The same model answers very differently depending on how you ask. Three controls:

### System prompt: who the model is and how it answers

The system prompt holds standing instructions, sent with every call. Choose one with `system` when a
conversation starts:

```sh
curl -s localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"message":"What is a JVM?","system":"You are a pirate. Answer in pirate speak, in two sentences."}'
# "Arrr, ye landlubber, be askin' about a JVM, eh? It be a Java Virtual Machine, a swashbucklin'
#  piece o' software that lets ye run Java code on any ship... er, computer that's got it installed, savvy?"
```

- Leave `system` out for the default, `chat.system-prompt` ("You are a helpful assistant. Answer
  clearly and briefly."). Send `"system": ""` for no system prompt at all.
- **Fixed per conversation.** Later turns keep it: leave `system` out, or send the same text. A
  different one returns **400**; start a new conversation instead. `GET` the conversation to see it.
- **Not part of the history.** It's stored separately, sent first on every call, and never dropped by
  the history limit.
- **Providers place it differently.** Ollama takes it as the first message, with `role: "system"`.
  Claude takes it as a separate top-level `system` field. The traffic log shows both.
- **Instructions can fade.** In a real run the pirate kept talking like a pirate on turn 2, but
  ignored "in two sentences". Small models follow some instructions more reliably than others.

### Sampling options: how random the answer is (local models only)

```json
{"message": "Invent a name for a coffee shop.", "options": {"temperature": 0, "seed": 42}}
```

| Option | Range | Effect |
|---|---|---|
| `temperature` | 0 to 2 | 0 = always the most likely word: focused and repeatable. Higher = more varied, and more likely to go wrong. |
| `top_p` | above 0, up to 1 | Only the most likely words, up to this total probability, are candidates. Usually change this *or* temperature. |
| `seed` | any number | Same seed + same prompt + same settings = the same answer |
| `num_ctx` | 256 or more | The context window in tokens: the most the model reads. Not a sampling setting. Only the lab takes it (`POST /api/lab/context`); chat returns **400**, because the OpenAI-compatible format has no such field. A longer input is cut silently (see the [lab](#llm-fundamentals-lab)). |

All are optional. With `temperature: 0` and `seed: 42`, the request above gave "Brewed Awakening Co."
twice in a row. A value out of range returns **400**.

**Claude doesn't take them.** Current Claude models reject `temperature`, `top_p` and `top_k` (the API
returns 400). Its replacement is *effort*, which sets how much the model thinks rather than how random
it is. So `options` on a Claude endpoint returns **400** right away, before any paid call.

### Prompt templates: prompts kept as files

Templates live in `src/main/resources/prompts/` as text files with `{{placeholders}}`. The leading `#`
lines describe the template. `GET /api/prompts` lists them; `POST /api/prompts/{name}` fills one in
and sends it to the local model. Each run is on its own (no conversation), and the response shows
the exact prompt that was sent:

```sh
curl -s localhost:8080/api/prompts/explain -H 'Content-Type: application/json' \
  -d '{"values":{"topic":"how a computer remembers things","audience":"a 12-year-old"}}'
# {"template":"explain","model":"llama3.1:8b","system":"You are a helpful assistant...",
#  "prompt":"Explain how a computer remembers things to a 12-year-old. Use at most five sentences.",
#  "reply":"..."}
```

The body can also have `system` and `options`. A missing value returns **400** naming it; an unknown
template returns **404**. The templates come in pairs, to compare techniques on the same input:

| Technique | Templates | What it shows |
|---|---|---|
| Zero-shot vs **few-shot** | `classify-sentiment` vs `classify-sentiment-few-shot` | Worked examples show the exact answer format, and the model copies it |
| Direct vs **chain of thought** | `solve` vs `solve-step-by-step` | Reasoning written out first: often more accurate on multi-step problems, but slower and more tokens |
| **Audience** | `explain` with different `audience` values | The same topic for a 12-year-old or an engineer |
| **Output format** | `summarize` with different `format` values | Bullet points, one sentence, a table |

Real results with `llama3.1:8b`, so you know what to expect. On a mixed review, zero-shot answered
"Mixed." and few-shot "mixed": both right, and few-shot matched the label format exactly. The default
system prompt ("answer briefly") already keeps the zero-shot answer short; try `"system": ""` to see
the difference. On the bat-and-ball puzzle both `solve` versions answered $0.05 (correct), and the
step-by-step one showed six steps of working. The differences grow with harder problems and smaller
models.

To add a template, add a `.txt` file to `src/main/resources/prompts/` and restart the app.

## Structured output

Apps usually need **data**, not prose: `{"sentiment": "mixed", "rating": 3}` that code can use. A model
only writes text, so the app has to make sure the JSON is there, has the right shape, and follows the
rules. `POST /api/extract/{task}` turns text into validated JSON:

```sh
curl -s localhost:8080/api/extract/contact -H 'Content-Type: application/json' \
  -d '{"text":"Had a great chat with Sam Lee from Acme today. Call him back on 555-0134."}'
# {"task":"contact","model":"llama3.1:8b","mode":"schema",
#  "data":{"name":"Sam Lee","email":null,"phone":"555-0134","company":"Acme"},
#  "attempts":[{"reply":"{ \"name\": \"Sam Lee\", ... }","errors":[]}]}
```

**Tasks** live in `src/main/resources/extract/`: a JSON Schema (`NAME.schema.json`) and a prompt
(`NAME.txt`) for each. `GET /api/extract` lists them.

| Task | Extracts | Shows |
|---|---|---|
| `review` | sentiment, rating 1 to 5, pros, cons, summary | enums and number ranges |
| `contact` | name, email, phone, company | `null` for anything not stated: does the model invent data? |
| `meeting` | title, date, time, attendees, location | relative dates: the app adds today's date to the prompt |

**Modes** (`"mode"` in the request). The prompt always includes the schema; only enforcement differs:

| Mode | The app sends (`response_format`, the standard field) | Guarantee |
|---|---|---|
| `schema` (default) | `{"type": "json_schema", "json_schema": {"schema": <the JSON Schema>, ...}}` | The shape is enforced while the model writes |
| `json` | `{"type": "json_object"}` | Valid JSON, but any shape |
| `prompt` | nothing | None: just asked for |

**Every answer is validated** against the full schema, then **retried** if it fails. The errors go back
to the model ("Your reply was not valid: /rating: must have a maximum value of 5. Reply again..."),
up to `extract.max-attempts` (3) tries. `attempts` in the response shows each reply and its errors.
After the last try: **422**, with all the attempts. Extraction uses `temperature: 0` unless `options`
says otherwise, because it should give the same facts every time.

**Claude** (`/api/claude/extract/{task}`, paid): `schema` mode uses Claude's *structured outputs*
(`output_config.format`). Claude doesn't support some schema rules (`minimum`, `maximum`, `maxLength`,
...), so it gets a copy without them, and the app still checks every rule afterwards. `json` mode and
`options` return **400**, before any call. Each attempt is a billed call; about $0.0002 on Haiku.

**Valid isn't the same as correct.** In a real run, "lunch next Tuesday" (asked on Wednesday
2026-12-09) gave `"date": "2026-12-13"`. That's a correctly formatted date, so it passed, but it's a
Sunday: the right answer was 2026-12-15. Validation checks the shape and the rules, not the truth. Real
apps let code do date maths, or give the model a small calendar; checking correctness is evaluation
(roadmap step 9).

Also from real runs with `llama3.1:8b`: on these inputs all three modes gave valid JSON on the first
try, and `contact` returned `null` instead of inventing an email. The modes differ more with longer
inputs, more complex schemas, smaller models and higher temperatures.

To add a task, add `NAME.schema.json` and `NAME.txt` (with `{{text}}`) to `src/main/resources/extract/`
and restart. Give every object `"additionalProperties": false` and list every field in `required` (use
`null` for "not stated"): Claude requires the first, and both make answers predictable. A test checks
the first.

## LLM fundamentals lab

Small experiments that make the inside of a model visible, all on the local model (free). Each
response explains what it shows. The ideas behind them are in
[docs/concepts.md](docs/concepts.md#4-llm-fundamentals), and summed up in the
[takeaways](docs/takeaways/04-llm-fundamentals.md).

| Endpoint | Shows | Body |
|---|---|---|
| `POST /api/lab/tokens` | How many tokens a text is, for Llama and Claude | `{"text": "...", "claude": true}` |
| `POST /api/lab/next-tokens` | Every token the model writes, with its top candidates and their probabilities | `{"prompt": "...", "top": 5, "maxTokens": 30, "options": {...}}` |
| `POST /api/lab/temperature` | The same prompt several times at several temperatures | `{"prompt": "...", "runs": 5, "temperatures": [0, 0.7, 1.5]}` |
| `POST /api/lab/context` | A secret at the start of a long text: is it still seen? | `{"fillerNotes": 300, "numCtx": 2048}` |
| `GET /api/lab/model` | Parameters, quantization, context length, speed on this machine | - |

Only the first field of each body is required (`context` needs none).

**How long they take.** On an M4 Pro, the whole lab runs in well under a minute. Three things set the
time of a model call:

1. **Writing the answer**, one token at a time: each token is a pass through all 8 billion parameters
   (about 49 tokens/s here). A coffee shop name (7 tokens) takes 0.15 s; a sentence (22 tokens) 0.5 s.
2. **Reading the prompt**, much faster because it's processed all at once, but a long prompt still
   adds up.
3. **Loading the model**, on the first call after a pause, and whenever `num_ctx` changes (Ollama
   reloads it with a different amount of memory reserved for context).

So the **temperature** requests (12 to 15 short calls, one after another) took 2.5 s and 6 s, and the
**context** requests (a 4,300-token prompt plus a reload) 5 to 15 s; they're marked in Postman and
`api.http`. A GPU (such as Apple Silicon's) does the many multiplications in parallel; without one,
expect everything to be roughly 10 to 20 times slower. Results from real runs on an M4
Pro with `llama3.1:8b`:

- **Tokens aren't words.** "The quick brown fox jumps over the lazy dog." is 9 words, 10 Llama
  tokens and 18 Claude tokens. Code and other languages split into more tokens per character: 11
  characters of Japanese and emoji were 7 Llama and 17 Claude tokens. Each model family has its own
  tokenizer, and paid APIs bill per token.

  Only the token counts come from the models (Ollama's `prompt_eval_count`, Anthropic's
  `input_tokens`). `characters`, `words` and `charactersPerToken` are counted by the app, in Java, for
  comparison: characters as Unicode code points (so 🙂 is 1, not Java's 2), words as text between
  spaces. "Words" is only rough: `def add(a, b):` counts as 3, and Japanese, written without spaces,
  counts as one word however long it is.
- **The model picks one token at a time.** For "The capital of France is", the first token's
  candidates were "The" 55%, "..." 23%, "Paris" 22%: three ways to start the same answer.
- **Hallucination is a likely-sounding guess.** Asked when Hebden Bridge's first public library
  opened, the first token was "I" 20%, "Unfortunately" 19%, "The" 13%, "185" 8%. At temperature 0 the
  model refused all 6 times; at temperature 1.0 it refused 3 times and gave **1858, 1896 and 1849** the
  other 3, each stated confidently.
- **Temperature changes the variety.** "Invent a name for a coffee shop" gave 1 distinct answer in 5 at
  temperature 0 and at 0.7, and 3 at 1.5.
- **A too-small context window cuts silently.** With a 4,283-token text and `numCtx` 2048, the model
  read only 1,026 tokens, lost the secret at the start, and still answered ("1"). With 8192 it found it.
- **The model file.** 8,030,261,312 parameters, Q4_K_M quantization: about 4.9 bits per parameter, so
  4.92 GB instead of about 16 GB. It read the prompt at about 180 tokens/s and wrote at about 49.

**Claude's token count** uses Anthropic's `count_tokens` endpoint, which is **free** (no model runs;
it has its own per-minute limit) but needs an API key. Without one, the response still has the Llama
count, and `claude.error` says why Claude wasn't counted. Send `"claude": false` to skip it.

## Multiple models

Any model you have pulled with Ollama can answer: add `"model"` to a chat request. No restart.

```sh
curl -s localhost:8080/api/models                     # what's installed, and what's in memory
curl -s localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"message":"What is 37 * 43?","model":"llama3.2:1b"}'
# {"model":"llama3.2:1b","reply":"741","thinking":null,"usage":{...},"seconds":1.5,"conversationId":"..."}
```

- **`GET /api/models`** lists every installed model: family, parameters, quantization, file size,
  context length, capabilities (tools, thinking, vision), license, and whether it's loaded and how much
  memory it takes.
- **A conversation keeps its model.** Leave `"model"` out to continue with it; a different one returns
  **400** (start a new conversation instead). Leave it out on a new conversation for the default,
  `ollama.model`.
- **`"reasoningEffort"`** (`"none"`, `"low"`, `"medium"`, `"high"`) asks a *thinking* model to reason
  before answering, or not at all. The reasoning comes back in `thinking`, once: it isn't kept in the
  conversation. It costs tokens and time. Models that can't think ignore it.
- **At most 2 models in memory** (`models.max-loaded`). Before loading a third, the app unloads the one
  used longest ago. Each loaded model takes its file plus room for its context (`llama3.2:1b`: 2.6 GB,
  `llama3.1:8b`: 9.2 GB), and the limit leaves the rest of the machine free.
- **`POST /api/compare`** sends one prompt to 1 or 2 models at temperature 0 and returns each answer
  with its thinking, token counts and seconds (`includedLoading` says whether loading the model was
  part of it).

```json
{"prompt": "What is 37 * 43? Answer with the number only.", "models": ["llama3.2:1b", "llama3.1:8b"]}
```

Results from real runs, `llama3.2:1b` (1.2 billion parameters, 1.3 GB) against `llama3.1:8b` (8
billion, 4.9 GB), both at temperature 0:

| Prompt | 1B | 8B |
|---|---|---|
| 37 × 43 (1591) | 741 ❌ | 1591 ✅ |
| 37 × 43 with the calculator tool | 1591 ✅ | 1591 ✅ |
| Translate a sentence into German | "die Treffen" ❌ (wrong article) | correct ✅ |
| Who wrote *The Remains of the Day*? | ✅ | ✅ |
| Bat and ball cost $1.10, the bat costs $1 more: the ball? (5 cents) | 5 cents ✅ | 5 cents ✅ |
| The ringed planets in order from the Sun | Saturn before Jupiter ❌ | Saturn before Jupiter ❌ |
| Sam (a girl) has 3 brothers, each has 2 sisters: how many sisters has Sam? (1) | 0 ❌ | 3 ❌ |

The 1B wrote about 3 times faster (about 155 tokens/s against 50). It's fine for simple facts, weak at
arithmetic, grammar and reasoning, and a tool fixes the arithmetic. Neither solved the reasoning puzzle:
that's what *thinking* models are for (to try once `qwen3.5:9b` is pulled; see
[docs/OLLAMA.md](docs/OLLAMA.md#trying-other-models)).

The lab takes a model too: `"model"` in its request bodies, `?name=` on `GET /api/lab/model`. The
background is in [concepts.md, section 5](docs/concepts.md#5-multiple-models).

## RAG: answers from documents

RAG (*retrieval-augmented generation*) lets a model answer from documents it was never trained on:
the app finds the passages that match the question and puts them in the prompt, and the model answers
from them and cites them. Setup: `ollama pull nomic-embed-text` (274 MB), then run the app from the
project folder.

```sh
curl -s -X POST localhost:8080/api/rag/index-docs      # this project's docs: 7 files → 160 chunks, 3 s
curl -s localhost:8080/api/rag/ask -H 'Content-Type: application/json' \
  -d '{"question":"What is the worst-case cost of one Claude request in this app?"}'
# {"answer":"... the worst-case cost of one Claude request is $0.004 per request, assuming
#   4 calls × 2,000 output tokens.", "citations":[1],
#  "sources":[{"n":1,"document":"README.md","section":"README.md > ... > Configuration","score":0.669,"text":"..."}, ...],
#  "model":"llama3.1:8b","usage":{"promptTokens":936,"completionTokens":34},"seconds":2.7}
```

How it works:
1. **Indexing** (once): each document is split at its headings, then into chunks of about 1,200
   characters with 200 overlapping. Each chunk becomes a vector of 768 numbers (*embedding*, from
   `nomic-embed-text`), kept in memory.
2. **Retrieval**: the question becomes a vector too, and the 4 chunks pointing in the most similar
   direction (*cosine similarity*, 1 = same meaning) are picked. `POST /api/rag/search` stops here: no
   chat model, so you can check what was found.
3. **Generation**: the chat model gets the numbered chunks and the question, with instructions to answer
   only from them, cite them as [1], [2], and say so when they don't cover the question.

| Endpoint | What it does |
|---|---|
| `POST /api/rag/index-docs` | Indexes `README.md`, `docs/*.md` and `docs/takeaways/*.md` (again: replaces them) |
| `POST /api/rag/documents` | `{"title", "text"}`: adds your own text |
| `GET` / `DELETE /api/rag/documents/{id}`, `DELETE /api/rag/documents` | Lists or removes documents |
| `POST /api/rag/search` | `{"query", "topK"}`: the closest chunks with their scores, no chat model |
| `POST /api/rag/ask` | `{"question", "topK", "model"}`: the answer, the source numbers it cites, every source used |
| `POST /api/lab/embeddings` | `{"texts": [...]}`: how close in meaning each pair is |

The documents are kept in memory: after a restart, index them again.

Results from real runs (`nomic-embed-text` + `llama3.1:8b`):

- **Grounded answers work.** Questions about the docs were answered with citations, the worst-case cost
  as $0.004 [1]. A question about an added note (the office plant is called Gerald and needs water on
  Mondays) was answered correctly: the model can't know that otherwise.
- **It says when the documents don't cover a question.** "What is the capital of France?": "the
  provided sources don't cover it", although the model knows the answer.
- **A citation isn't proof.** Asked about `models.max-loaded`, the 8B answered correctly, then added
  "The default system prompt is empty [1]". The source says "empty = none": what an empty value does,
  not the default. Checking answers against their sources is evaluation (step 9).
- **Small models follow the format less.** `llama3.2:1b` gave the right value for `models.max-loaded`,
  with no citation.
- **Embeddings measure topic, not truth.** "The meeting moved to Thursday" vs "The meeting was not
  moved": 0.71, close to a true paraphrase ("We now meet on Thursdays": 0.84). Retrieval finds
  related text; the chat model has to read it. "car" / "automobile" 0.91, "cat" / "kitten" 0.84,
  "cat" / "invoice" 0.40.

**Settings tested** on 10 questions whose answer is known to be in the docs: is the right chunk the
first result, and is it among the 4 sent to the model?

| Chunks (characters / overlap) | Prefixes | Chunks | First result right | In the top 4 |
|---|---|---|---|---|
| 1200 / 200 (default) | on | 160 | **8 / 10** | **10 / 10** |
| 1200 / 200 | off | 160 | 6 / 10 | 10 / 10 |
| 400 / 80 | on | 422 | 7 / 10 | 8 / 10 |
| 3000 / 300 | on | 103 | 7 / 10 | 10 / 10 |

Small chunks lose context (a number without the sentence that says what it is); big ones mix
several topics into one vector and make the prompt longer. `nomic-embed-text` was trained with
`search_query:` / `search_document:` prefixes, and leaving them out made the first result worse. Ten
questions is a small test: step 9 (evaluation) does this properly.

Background: [concepts.md, section 7](docs/concepts.md#7-rag).

## Seeing what's sent to the model

Every call to a model is logged to the console (the IDE's Run window), step by step. One
`/api/tools/chat` request looks like this (timestamps and prefixes shortened; the system prompt is the
default one):

```
INFO  req-db2f → POST /api/tools/chat
INFO  req-db2f user: "What is 37 * 43? Use the calculator."
INFO  req-db2f conversation c9ef0e97-... on llama3.2:1b (0 earlier message(s))
INFO  req-db2f round 1
INFO  req-db2f → openai-compatible llama3.2:1b: 1 message(s) + system prompt "You are a helpful assistant...", 2 tool(s)
DEBUG req-db2f openai-compatible request JSON:   { ...exact JSON sent... }
DEBUG req-db2f openai-compatible response JSON:  { ...exact JSON received... }
INFO  req-db2f ← openai-compatible llama3.2:1b: tool call(s) [calculate {"expression":"37 * 43"}] (tokens in 318 / out 19, 0.2 s)
INFO  req-db2f tool calculate {expression=37 * 43} → 1591
INFO  req-db2f round 2
INFO  req-db2f → openai-compatible llama3.2:1b: 3 message(s) + system prompt "You are a helpful assistant...", 2 tool(s)
INFO  req-db2f ← openai-compatible llama3.2:1b: answer "The calculation of 37 * 43 is 1591." (tokens in 109 / out 14, 0.1 s)
INFO  req-db2f ← 200 in 0.4 s, 2 model call(s), 1 tool call(s)
```

A thinking model's lines also show `after thinking "..."`; a model the app had to make room for shows
`unloading <model> ... before loading <model>`.

How to read it:
- **`req-61c4`** groups the lines of one request, even when several requests run at once.
- **`→` / `←`** mark what goes to the model and what comes back.
- **Rounds** are the tool loop. In round 1 the model asks for a tool instead of answering. The app runs
  the tool, adds the result to the conversation (now 3 messages), and asks again.
- **Tokens in / out** are the response's `usage` (`prompt_tokens`, `completion_tokens`). The app sends
  the whole conversation *and* the tool definitions on every call, because the model remembers nothing
  between calls. Ollama reuses the part of the input it processed on the previous call (its cache), and
  then counts only the new part: that's why round 2 above reports fewer input tokens than round 1 even
  though it sends more. Treat the numbers as Ollama's statistics, not an exact prompt size. Claude
  reports `input_tokens` / `output_tokens`, which is what it bills by.
- **The first call after a pause is slower:** Ollama has to load the model into memory first. The
  standard format has no timings; the lab (Ollama's own API) shows them.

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
| `ai-101-springboot.postman_collection.json` | Local endpoints, conversations, system prompts, options, prompt templates, structured output, the fundamentals lab, model choice and comparison, RAG (needs `nomic-embed-text`), and the error checks. Requests for `qwen3.5:9b` and `gemma4:e4b` need those models pulled first. | free (the lab's token requests also make a free Claude token count, if an API key is set) |
| `ai-101-springboot-claude-PAID.postman_collection.json` | Claude endpoints | **paid**, every request is billed (except the ones marked free) |

The Claude requests are in their own collection, so running the free one can never call Claude.
Both use a `baseUrl` variable (default `http://localhost:8080`).

`PostmanCollectionSyncTest` keeps them current. `mvn test` fails if:
- an endpoint has no Postman request
- a request points at an endpoint that no longer exists
- a Claude request is in the free collection

`ApiHttpSyncTest` does the same for `api.http`: every endpoint has a request, every request has an
endpoint, and every Claude request is in its `Claude (PAID ...)` section.

When you add, rename or remove an endpoint, update both the collections and `api.http`.

## How the code is organized

Base package `com.example.ai101`. Diagrams, a request step by step, and a "which folder?" table are in
**[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

```
com.example.ai101
├── api/            request/response records, answers, common errors       (shared)
├── conversation/   conversation memory: store interface + in-memory store (shared)
├── tools/          the tools, and ToolRunner that runs them               (shared)
├── trace/          model traffic logging, request ids                     (shared)
├── prompts/        prompt templates and /api/prompts                      (shared)
├── extract/        structured output: tasks, validation, the retry loop   (shared)
├── rag/            RAG: chunking, the vector store, retrieval, answers    (shared)
├── openaicompat/   GENERATE TEXT with local models, in the OpenAI-compatible format:
│                   chat, tools, prompts, extract, compare, embeddings
├── ollama/         HOST & INSPECT local models, with Ollama's own API:
│                   model catalog, loaded-models limit, lab/ (the fundamentals experiments)
└── claude/         Claude through the Anthropic SDK (only on /api/claude, paid)
```

### How a request flows

```
POST /api/tools/chat
  → LocalController             checks the JSON body
  → LocalChatService            loads the conversation and its model, runs the tool loop, saves the turn
      → ModelMemoryGuard        makes room in memory if needed (at most 2 models)
      → OpenAiCompatClient      one HTTP call per round:  POST http://localhost:11434/v1/chat/completions
      → ToolRunner              runs each tool the model asks for
  ← {"model", "reply", "thinking", "toolCalls", "usage", "seconds", "conversationId"}
```

The Claude path is the same shape: `ClaudeController` → `ClaudeToolChatService` → Anthropic SDK and
`ToolRunner`. Plain chat (`/api/chat`) skips the tools: one model call per request.

### Classes

| Package / class | Role |
|---|---|
| `Ai101Application` | Spring Boot entry point |
| `api/ChatApi` | HTTP request/response records, shared by both providers |
| `api/ModelOptions` | Sampling settings (temperature, top_p, seed) and the context window (num_ctx) for local models |
| `api/ChatAnswer`, `api/ToolAnswer` | What the chat services return to the controllers |
| `api/ApiExceptionHandler` | Common errors: 400, 404, 409, 422 |
| `openaicompat/LocalController` | `/api/chat`, `/api/tools/chat`, `/api/llama/...` (the original names) and the local conversations |
| `openaicompat/LocalChatService` | Chat with any local model, with or without tools; a conversation keeps its model |
| `openaicompat/OpenAiCompatClient`, `openaicompat/OpenAiCompatConfig`, `openaicompat/OpenAiCompatApi` | Client for the OpenAI-compatible API (`POST /v1/chat/completions`), its settings and conversation store, its wire format |
| `openaicompat/OpenAiCompatStructuredModel`, `openaicompat/LocalExtractController` | Structured output through `response_format`; `POST /api/extract/{task}` |
| `openaicompat/Comparer`, `openaicompat/CompareController`, `openaicompat/CompareApi` | `POST /api/compare` |
| `ollama/OllamaClient`, `ollama/OllamaConfig` | HTTP client for Ollama's own API (no SDK needed): model details, raw calls for the lab |
| `ollama/ModelCatalog`, `ollama/ModelController`, `ollama/ModelsApi` | `GET /api/models` |
| `ollama/ModelMemoryGuard` | At most `models.max-loaded` models in memory: unloads the least recently used first |
| `ollama/OllamaExceptionHandler` | Ollama errors: 503 not running, 502 model missing (lab) |
| `claude/ClaudeController` | `/api/claude/...` |
| `claude/ClaudeChatService` | Plain chat: one call, no tools |
| `claude/ClaudeToolChatService` | Tool-use loop |
| `claude/ClaudeConfig` | Anthropic SDK client, conversation store |
| `claude/ClaudeExceptionHandler` | Claude API errors: bad API key → 502, rate limited → 429, other API errors → 502 |
| `claude/ClaudeTrace`, `claude/ClaudeReplies` | Claude traffic logging; reading reply text |
| `conversation/ConversationStore` | Interface: start or continue, save, release, find, delete. A conversation keeps its system prompt. |
| `conversation/InMemoryConversationStore` | The implementation: limits, trimming, expiry |
| `prompts/PromptController` | `/api/prompts`: list templates, fill one in and send it to the local model |
| `prompts/PromptTemplates`, `prompts/PromptTemplate` | Reads the template files; fills in placeholders |
| `extract/Extractor` | The structured output loop: ask, validate against the schema, send errors back, retry |
| `extract/ExtractionTasks`, `extract/ExtractionTask` | Reads the task files; validates answers (networknt json-schema-validator) |
| `extract/StructuredModel` | Interface each provider implements: one call that returns the reply text |
| `extract/ExtractController` | `GET /api/extract`: the tasks and their schemas |
| `claude/ClaudeStructuredModel`, `claude/ClaudeExtractController` | Claude's structured outputs; `POST /api/claude/extract/{task}` |
| `ollama/lab/Lab`, `ollama/lab/LabController`, `ollama/lab/LabApi` | The fundamentals experiments: tokens, next-token probabilities, temperature, context window, model file |
| `claude/ClaudeTokenCounter` | Claude's free `count_tokens` endpoint, minus the message framing |
| `rag/Chunker` | Splits a document at headings, then into chunks of `rag.chunk-size` characters with overlap |
| `rag/Embedder`, `openaicompat/OpenAiCompatEmbedder` | Text to vectors through `POST /v1/embeddings`, with the model's query/document prefixes |
| `rag/VectorStore`, `rag/InMemoryVectorStore` | Chunks and their vectors; finds the closest by cosine similarity |
| `rag/RagService`, `rag/RagController`, `rag/RagApi` | `/api/rag/...` and `/api/lab/embeddings`: index, search, ask with citations |
| `tools/AgentTool` | Interface every tool implements |
| `tools/ToolRunner` | Runs a requested tool; any problem becomes an error result for the model |
| `tools/CalculatorTool`, `tools/CurrentTimeTool` | The built-in tools |
| `trace/AiTrace`, `trace/RequestTraceFilter` | Model traffic logging, request ids |

Both tool loops work the same way. Each sends the conversation with the tool list, runs every tool
the model asks for, sends the results back, and repeats until the model answers. A loop gives up
after `*.max-tool-rounds` round trips. Only the message format differs:

| | Claude | OpenAI-compatible (local) |
|---|---|---|
| Model asks for a tool | `stop_reason: "tool_use"` + `tool_use` blocks | `message.tool_calls`, arguments as a JSON *string* |
| Results go back as | `tool_result` blocks in one user message, with the call's id | one `role: "tool"` message per call, with its `tool_call_id` |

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
(strict mode: every property required, no extra properties) and `openAiDefinition()` builds the
OpenAI-compatible format used for every local model.

Throw `IllegalArgumentException` for bad input. The message goes back to the model as an error
result so it can correct itself.

## Configuration
In `src/main/resources/application.properties`:

- **Server:** `server.port` (8080), `server.address=127.0.0.1`. The app only accepts requests from
  this machine, because the `/api/claude` endpoints are billed and have no login. Remove the line
  only if other machines need access, and add authentication first.

- **Local models:** `ollama.model` (the default model, e.g. `llama3.1:8b`; a request can choose another),
  `openaicompat.base-url` (where text is generated: Ollama's OpenAI-compatible API,
  `http://localhost:11434/v1`), `openaicompat.api-key` (empty for Ollama; hosted providers need one),
  `ollama.base-url` (Ollama's own API, for the catalog, the memory limit and the lab), `ollama.timeout`
- **Claude:** `claude.model`, `claude.max-tokens`
- **Several models:** `models.max-loaded` (2), the most models in memory at once
- **RAG:** `rag.embedding-model` (`nomic-embed-text`), `rag.query-prefix` / `rag.document-prefix`,
  `rag.docs-root` (where `README.md` and `docs/` are), `rag.chunk-size` (1200) / `rag.chunk-overlap`
  (200) characters, `rag.top-k` (4), `rag.max-document-chars`, `rag.max-chunks`
- **Both:** `*.max-tool-rounds`, `chat.system-prompt` (the default system prompt; empty = none)

Limits that protect cost and time (the reason for each value is also in `application.properties`):

| Setting | Value | Why |
|---|---|---|
| `claude.max-tokens` | 2000 | Longest reply per call. Output tokens cost 5× input, so this is the main cost cap. A reply that hits it is cut off (`stop_reason: max_tokens`). |
| `claude.max-tool-rounds` | 3 | Each round is a paid call, plus one final call: at most 4 calls. Claude can ask for several tools in one round, so most questions need 1 round. More usually means it's stuck. |
| `ollama.max-tool-rounds` | 5 | Free, but small local models sometimes repeat a tool call, and each round takes seconds. |
| `extract.max-attempts` | 3 | First try plus two retries with the errors. A model that can't fix its JSON after two rounds of feedback rarely does on the third; on Claude every attempt is billed. |
| `models.max-loaded` | 2 | Each loaded model takes its file size plus room for the context (Llama 8B: 9.2 GB); two leaves most of the memory for other work. The least recently used one is unloaded first. |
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
