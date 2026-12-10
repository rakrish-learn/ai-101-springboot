# AI application engineering concepts, as built in this project

One section per concept: what it is, how this project does it, the trade-offs, and how you'd do it in
Python. It grows with each step of the [AI-101 roadmap](ROADMAP.md), which has the full plan and the
later levels.

| # | Concept | Status |
|---|---|---|
| - | [Tool calling](#tool-calling) | built |
| - | [Seeing the model traffic](#seeing-the-model-traffic) | built |
| 1 | [Conversation memory](#1-conversation-memory) | built |
| 2 | [Prompt engineering](#2-prompt-engineering) | built |
| 3 | [Structured output](#3-structured-output) | built |
| 4 | [LLM fundamentals](#4-llm-fundamentals) | built |
| 5 | [Multiple models, OpenAI-compatible API](#5-multiple-models) | built |
| 6 | Multimodal (vision) | |
| 7 | [RAG](#7-rag) | built (core) |
| 8 | Guardrails | |
| 9 | Evaluation | |
| 10 | Observability | |
| 11-12 | MCP server and client | |
| 13-14 | Workflows, agents, multi-agent | |
| 15 | Production | |

---

## Tool calling

**What it is.** A model can only write text. Tool calling lets it *ask the app* to run a function, such
as a calculator, and use the result. The model never runs anything itself.

**How it works.**
1. The app sends the question plus a list of tools: name, description and an input schema (JSON Schema).
2. Instead of answering, the model replies "call `calculate` with `{"expression": "6 * 7"}`".
3. The app runs the tool and sends the result back as a new message.
4. The model answers using the result, or asks for another tool. This loop is the core of every "agent".

**In this project.** `tools/AgentTool` describes a tool once. `claudeDefinition()` builds Claude's
format, `openAiDefinition()` the OpenAI-compatible one used for local models. `tools/ToolRunner` runs
whatever the model asks for and turns any problem into an error result. The loops are in
`openaicompat/LocalChatService` and `claude/ClaudeToolChatService`; put them side by side and only the
message format differs.

**Trade-offs.**
- The model decides *when* to call a tool from the description, so write descriptions carefully.
- Each round is another model call: slower and, on paid models, more expensive. Hence
  `*.max-tool-rounds`.
- Small local models are less reliable at picking tools than large hosted ones.

**In Python.** Same loop. Local models: the `openai` package pointed at Ollama (see
[section 5](#in-python-1)), or Ollama's own `POST /api/chat` with a `tools` list. Claude: the `anthropic` package, `client.messages.create(..., tools=[...])`, then check
`stop_reason == "tool_use"`.

---

## Seeing the model traffic

**What it is.** Logging exactly what goes to the model and what comes back. It's the quickest way to
understand any AI app, and the start of *observability* (roadmap step 10).

**In this project.** The `ai.trace` logger. INFO gives one line per step with token counts, DEBUG adds
the full JSON. Every line carries a request id. See the README section "Seeing what's sent to the model".

**What it teaches.** The model sees the whole conversation and all tool definitions on *every* call.
The first call after a pause is slow because the model has to load. Providers count tokens in their own
ways; for example, Ollama's docs don't fully explain its counts once caching is involved.

**In Python.** The `logging` module with a dedicated logger, plus `json.dumps(body, indent=2)`. The
`anthropic` package also has a built-in debug log (`ANTHROPIC_LOG=debug`).

---

## 1. Conversation memory

**What it is.** Models are **stateless**: each call starts from nothing. A chat that "remembers" is an
app that stores the conversation and sends **all of it** with every new message.

```
Turn 1 sends:  [user: "My name is Sam."]
Turn 2 sends:  [user: "My name is Sam.", assistant: "Nice to meet you, Sam!", user: "What is my name?"]
```

**In this project.**
- `conversation/ConversationStore` is an interface; `InMemoryConversationStore` keeps conversations in
  a map. There are two instances: Ollama messages (`Map`) and Claude messages (`MessageParam`).
- Requests send an optional `conversationId`; responses return it.
- Each turn: load the history → add the question → call the model (and any tools) → add the reply →
  save. A failed turn saves nothing.
- `GET /api/llama/conversations/{id}` shows exactly what the model will receive next.
  `DELETE` with an id forgets one conversation; `DELETE /api/llama/conversations` forgets all of them.

**Trade-offs.**

| Choice | Why | Cost |
|---|---|---|
| Resend the full history | The only way the model "knows" earlier turns | Input tokens grow every turn: slower, and billed on Claude |
| Keep the last 20 messages | Bounds tokens and cost | The model forgets older turns. Summarizing old turns is an alternative. |
| Cut only before a user message | A tool call and its result must stay together; Claude rejects a split | A very long single turn is kept whole |
| Separate plain and tools conversations | Claude rejects tool history when no tools are offered | Can't switch endpoints mid-conversation |
| In memory | Simple, nothing to install | Lost on restart; one app instance only. Redis or a database fix both (AI-401). |
| One request at a time per conversation (409 otherwise) | Two parallel turns would overwrite each other's history | The client must wait for the previous reply |

**Related ideas for later.**
- *Summarization memory:* replace old turns with a short summary.
- *Long-term memory:* remember facts about a user across conversations, using RAG (roadmap step 7).
- *Prompt caching:* providers reuse the unchanged start of a long history. You can see Ollama's
  "from cache" counts in the log. Claude has explicit prompt caching (roadmap step 15).

**In Python.** The same idea, about 15 lines (simplified: no expiry, locking or safe trimming):

```python
import uuid
import httpx

conversations: dict[str, list[dict]] = {}

def ask(prompt: str, conversation_id: str | None = None) -> tuple[str, str]:
    conversation_id = conversation_id or str(uuid.uuid4())
    messages = list(conversations.get(conversation_id, []))   # the stored history
    messages.append({"role": "user", "content": prompt})
    r = httpx.post("http://localhost:11434/api/chat",
                   json={"model": "llama3.1:8b", "messages": messages, "stream": False}, timeout=300)
    r.raise_for_status()
    reply = r.json()["message"]
    messages.append(reply)
    conversations[conversation_id] = messages[-20:]             # naive trim: may split a tool pair
    return reply["content"], conversation_id
```

To match the Java version:
- `cachetools.TTLCache(maxsize=1000, ttl=1800)` gives the size limit and idle expiry.
- A `threading.Lock` per conversation gives the one-request-at-a-time rule.
- Trim only before `role == "user"` messages.
- For Claude, the `anthropic` package works the same way: `client.messages.create(messages=history, ...)`,
  then append `{"role": "assistant", "content": response.content}`.

---

## 2. Prompt engineering

**What it is.** Controlling a model's answer through *how you ask*: who it should be (system prompt),
how random it is (sampling), and how the request itself is written (templates and techniques). No
retraining involved: the same model, different input.

**In this project.**
- **System prompt** (`system` in a request, default `chat.system-prompt`): fixed when a conversation
  starts and stored next to it, not in the history. Sent first on every call. Ollama gets it as a
  `role: "system"` message; Claude as a separate top-level `system` field.
- **Sampling options** (`options`: `temperature`, `top_p`, `seed`): passed to Ollama's `options`
  object. Refused for Claude with a 400, because current Claude models reject sampling settings.
- **Templates** (`src/main/resources/prompts/*.txt`, `POST /api/prompts/{name}`): prompts kept as
  files with `{{placeholders}}`, in pairs that compare techniques.

**The techniques.**

| Technique | How | When it helps | Cost |
|---|---|---|---|
| **System prompt** | Standing instructions: role, tone, rules, format | Every app: it's where the app's behavior is defined | Sent (and on Claude billed) with every call |
| **Zero-shot** | Just ask | Simple, well-known tasks | - |
| **Few-shot** | Show a few worked examples first | Exact output formats, labels, unusual tasks | Longer prompt: more input tokens |
| **Chain of thought** | Ask it to reason step by step before answering | Math, logic, multi-step problems | Much more output: slower and dearer |
| **Role / audience** | Say who the answer is for | Explanations, tone | - |
| **Output format** | Say exactly what shape you want | Anything another program or person will read | - |
| **Temperature** | 0 for facts and repeatability, higher for ideas | Brainstorming vs extraction | High values make mistakes more likely |

**Trade-offs and lessons.**

| Choice | Why | Cost |
|---|---|---|
| System prompt fixed per conversation | Earlier and later answers come from the same instructions | To change it, start a new conversation |
| System prompt outside the history | Never dropped by the history limit | One more thing stored per conversation |
| Templates as files, not strings in code | Prompts can be read, compared and changed without touching Java | A typo in a placeholder is only caught when the template is used (400) |
| Sampling options for local models only | Current Claude models reject them; *effort* replaced them | Different controls per provider: the app has to know |

- **Models don't always follow instructions.** In a real run the pirate system prompt held for two
  turns, but "in two sentences" was ignored on the second. Check outputs; don't assume.
- **Techniques matter more for harder tasks and smaller models.** On easy examples `llama3.1:8b` was
  right with or without few-shot or step-by-step. Measuring this properly is evaluation (step 9).
- **Prompt engineering vs the alternatives.** Try prompting first: it's instant and free. Use RAG
  (step 7) when the model lacks *knowledge*, and fine-tuning (AI-301) when it needs a new *skill or
  style* that prompting can't get reliably.
- **Thinking models** (step 5) do chain of thought internally. On Claude that's what *effort* controls.

**What the model really sees.** What you send isn't always all the model gets:
- **The system prompt is sent once per call, never stored in the history.** Each call is built fresh:
  `[system prompt] + [stored history] + [new question]`. So it never piles up, and the history limit
  never cuts it.
- **Templates on the server add text.** Ollama turns the JSON messages into one long text using the
  model's *chat template*; see it with `ollama show llama3.1:8b --template`. For Llama 3.1, a tools
  request gets Ollama's own system text ("You are a helpful assistant with tool calling
  capabilities...") even with no system prompt of ours, and the tool list is pasted into the last user
  message. Plain chat with no system prompt gets no system text at all. That was this app before step
  2; `"system": ""` does the same now.
- **Providers can add text too.** With tools, Claude's API adds its own tool-use system prompt, counted
  in input tokens. Neither addition shows in our log, because it happens after our request arrives.

**In real apps.** A system prompt is almost always sent, and usually much longer than ours: role and
purpose, rules, tone and format, facts the model can't know (today's date, the user's plan), and how to
use the tools. Chat products like claude.ai send long ones; Anthropic publishes claude.ai's in its
release notes. Over the API there's no default; the developer writes it. Teams keep system prompts in
files, version and review them, test changes with evaluations (step 9), and use prompt caching
because they're resent on every call (step 15). The name varies: Claude's top-level `system` field,
`role: "system"` in Ollama and older OpenAI APIs, and the "developer" message in newer OpenAI models.
Two cautions: **a system prompt is not a security boundary.** Users can try to override it or make it
leak (prompt injection, step 8), so never put secrets in it. And **models don't follow it perfectly**,
so check important rules in code too.

**In Python.** System prompt, options and a template with Ollama, in a few lines:

```python
import httpx

TEMPLATE = "Explain {topic} to {audience}. Use at most five sentences."

def ask(prompt: str, system: str = "", temperature: float | None = None) -> str:
    messages = [{"role": "system", "content": system}] if system else []
    messages.append({"role": "user", "content": prompt})
    body = {"model": "llama3.1:8b", "messages": messages, "stream": False}
    if temperature is not None:
        body["options"] = {"temperature": temperature}
    r = httpx.post("http://localhost:11434/api/chat", json=body, timeout=300)
    return r.json()["message"]["content"]

print(ask(TEMPLATE.format(topic="memory", audience="a 12-year-old"), system="Be friendly."))
```

With the Anthropic Python SDK the system prompt is a separate argument:
`client.messages.create(model=..., system="Be friendly.", messages=[...], max_tokens=...)`.

---

## 3. Structured output

**What it is.** Getting **data** a program can use, such as JSON with known fields, instead of prose.
Three levels of enforcement, plus the app's own checks:

| Level | How | Guarantees |
|---|---|---|
| Prompt only | "Reply with JSON like this..." | Nothing: chatty text, missing fields or broken JSON are possible |
| JSON mode | `response_format: {"type": "json_object"}` (Ollama's own API: `format: "json"`) | Parseable JSON, any shape |
| Schema (*constrained decoding*) | `response_format: {"type": "json_schema", ...}` (Ollama's own: `format: <schema>`), Claude `output_config.format` | The shape. While the model writes, tokens that would break the schema aren't allowed. |
| **Validation in the app** | Check the answer against the full schema | The rules (ranges, formats), whatever the provider did |
| **Retry with feedback** | Send the errors back and ask again | A second chance, usually enough |

**In this project.**
- A **task** is a JSON Schema plus a prompt, both files (`src/main/resources/extract/`). The schema is
  the single source of truth: it's in the prompt, sent to the provider for enforcement, and used to
  validate the answer.
- `extract/Extractor` is the loop, written once: ask, parse, validate, retry with the errors (at most
  `extract.max-attempts`). Each provider implements `StructuredModel`: one call, reply text back.
- **Ollama** enforces the schema through `format`. **Claude** uses structured outputs, but rejects some
  rules (`minimum`, `maximum`, `maxLength`, ...), so it gets a copy without them; the app checks them.
  Anthropic's Python and TypeScript SDKs do the same thing automatically.
- The response shows every attempt: the raw reply and its errors.

**Trade-offs and lessons.**

| Choice | Why | Cost |
|---|---|---|
| Schema in the prompt, in every mode | The model needs to know the shape and the meaning of each field; enforcement only blocks wrong shapes | Longer prompt |
| Every field `required`, missing ones `null` | The model must say "not stated" explicitly; consumers never deal with absent keys | Slightly bigger schemas |
| Validate even when enforced | Providers enforce the shape, not every rule, and not truth | A little code (a validator library) |
| Retry with the errors | Models are good at fixing their own mistakes when told exactly what's wrong | Each retry is another call: time, and on Claude money |
| `temperature: 0` for extraction | The same input should give the same facts | Less able to rephrase |
| Tolerate a Markdown code block around the JSON | Models often wrap JSON in one | - |

- **Valid isn't correct.** "Next Tuesday", asked on Wednesday 2026-12-09, became 2026-12-13, a Sunday.
  It passed validation because it's a well-formed date. Give the model the facts it needs (a calendar),
  or let code do what code does better (date maths), and measure correctness with evaluation (step 9).
- **Tool calling is structured output too.** A tool's input schema (with Claude's `strict: true`) is
  the same mechanism: the model fills in JSON that matches a schema.
- **When enforcement isn't available** (some models and providers), prompt plus validation plus retry
  still works well; that's how it was done before constrained decoding existed.

**In Python.** Pydantic defines the shape, gives the JSON Schema, and validates:

```python
from typing import Literal
import httpx
from pydantic import BaseModel, Field, ValidationError

class Review(BaseModel):
    sentiment: Literal["positive", "negative", "mixed"]
    rating: int = Field(ge=1, le=5)
    pros: list[str]
    cons: list[str]

def extract(text: str, attempts: int = 3) -> Review:
    messages = [{"role": "user", "content": f"Analyze this review as JSON:\n{text}"}]
    for _ in range(attempts):
        r = httpx.post("http://localhost:11434/api/chat", timeout=300, json={
            "model": "llama3.1:8b", "messages": messages, "stream": False,
            "format": Review.model_json_schema(), "options": {"temperature": 0}})
        reply = r.json()["message"]["content"]
        try:
            return Review.model_validate_json(reply)
        except ValidationError as e:          # send the errors back and try again
            messages += [{"role": "assistant", "content": reply},
                         {"role": "user", "content": f"Invalid: {e}. Reply with corrected JSON only."}]
    raise ValueError("no valid answer")
```

With Claude, the Anthropic SDK does it in one call: `client.messages.parse(..., output_format=Review)`
returns a validated `Review`. The *Instructor* library adds the retry loop for many providers.

---

## 4. LLM fundamentals

**Revising?** Start with the one-page [takeaways](takeaways/04-llm-fundamentals.md).

**What it is.** What a model actually is and does, seen through experiments rather than read about:
`/api/lab/...` (see the [README](../README.md#llm-fundamentals-lab)). All numbers below are from real
runs of `llama3.1:8b` on an M4 Pro.

### Tokens

A model doesn't read letters or words: a **tokenizer** first splits text into **tokens**, common pieces
of text from a fixed vocabulary (128,256 of them for Llama 3.1). Common words are one token; rare words,
code, other languages and emoji take several.

| Text | Characters | Llama tokens | Claude tokens |
|---|---|---|---|
| The quick brown fox jumps over the lazy dog. | 44 | 10 | 18 |
| `def add(a, b):` + newline + `    return a + b` | 31 | 11 | 13 |
| こんにちは世界 🙂🙂🙂 | 11 | 7 | 17 |

The token counts come from the models. The characters (and the `words` and `charactersPerToken` in
the lab's response) are counted by the app, for comparison:

- **Characters** are Unicode *code points*: `text.codePointCount(...)`, not `text.length()`. Java
  stores text as UTF-16, where an emoji like 🙂 is 2 `char`s; as a code point it's 1. Some emoji are
  still several code points: 👍🏽 (thumb + skin tone) is 2, a family emoji joined with invisible
  joiners can be 5 or more.
- **Words** are pieces of text between spaces (`split("\\s+")`). Fine for English, rough for code
  (`def add(a, b):` is 3 "words"), and wrong for languages written without spaces: こんにちは世界 is
  one "word". That's part of why models use tokens: a tokenizer splits any text, in any language,
  into pieces from its vocabulary, with no need for spaces.

- **Every model family has its own tokenizer**, so the same text is a different number of tokens.
  Compare costs and limits in tokens *of that model*.
- **Tokens are the unit of everything:** context limits, speed (tokens per second) and price (per
  million tokens, with output costing more than input). In step 1's logs, "tokens in" grew every turn
  because the whole history is resent.
- **Counting.** Ollama has no tokenize endpoint, so the lab sends the text with `raw: true` (no chat
  template) and reads `prompt_eval_count`, minus 1 for the hidden start-of-text token. Anthropic has a
  free `count_tokens` endpoint; it counts a whole message, so the lab subtracts the framing (about 8
  tokens, measured with a one-token message). Never estimate Claude tokens with another model's
  tokenizer (such as OpenAI's `tiktoken`): the counts differ a lot.

### Next-token prediction and hallucination

A language model does one thing: given the tokens so far, give a **probability for every token** in its
vocabulary to come next. The app (or Ollama) picks one, appends it, and asks again, until an
end-of-text token. That's all "writing" is. Ollama's `logprobs` show those probabilities:

```
"Complete the sentence: The capital of France is"
  first token:  "The" 55%  "..." 23%  "Paris" 22%      → wrote "The capital of France is Paris."
```

**Hallucination** comes from the same mechanism. The model has no list of facts to check; it continues
with what *sounds* likely. Asked when Hebden Bridge's first public library opened:

```
  first token:  "I" 20%  "Unfortunately" 19%  "The" 13%  "185" 8%
```

At temperature 0 the most likely token always wins, so it refused 6 times out of 6. At temperature 1.0
it refused 3 times and answered the other 3 with **1858, 1896 and 1849**, each in a confident sentence.
The 8% for "185" was the start of an invented year.

- **Low probabilities are a warning sign,** but not proof: a model can be confidently wrong, and an
  unsure token can be harmless wording ("unable" vs "not").
- Invented names (a "Nobel Prize in Underwater Chess", a novel that doesn't exist) were refused every
  time: hallucinations come more from **real but obscure** facts, where the model half-knows the topic.
- **Defences:** give the model the facts (RAG, step 7), allow and ask for "I don't know", keep
  temperature low for facts, and measure (evaluation, step 9).

### Temperature

The probabilities are turned into a choice by **sampling**. Temperature reshapes them first: 0 always
takes the top token; below 1 sharpens the differences; above 1 flattens them, so unlikely tokens win
more often. `top_p` instead keeps only the top tokens up to that total probability.

| Prompt | Temperature 0 | 0.7 | 1.5 |
|---|---|---|---|
| "Invent a name for a coffee shop", 5 runs | 1 distinct | 1 distinct | 3 distinct |

Even at 1.5, all five were variations of "Brewed Awakening": when one answer is far more likely than
the rest, temperature changes little. For the library question, 1.0 already changed the *facts*. Use
low temperatures for facts and data, higher ones for variety.

### Context window

The **context window** is the most tokens a model reads at once: system prompt, history, documents, tool
results and the question together, plus its answer. Llama 3.1 was trained for 131,072 tokens; Ollama
uses a smaller window unless told otherwise (`options.num_ctx`; on this machine the default was 32,768).

**What counts.** The window is one shared space for everything the model reads *and* writes in one call:

```
┌───────────────────────────── num_ctx tokens ─────────────────────────────┐
│ template │ system prompt │ tools │ history │ new message │ answer being written → │
└──────────────────────────────────────────────────────────────────────────┘
          input: prompt_eval_count                              output: eval_count
```

- Only what reaches the model counts, not the app's own request fields (such as the lab's
  `fillerNotes` and `numCtx`).
- **The chat template** adds marker tokens around every message. A single user message with Llama 3.1
  becomes:
  ```
  <|begin_of_text|><|start_header_id|>user<|end_header_id|>⏎⏎ ...the text... <|eot_id|>
  <|start_header_id|>assistant<|end_header_id|>⏎⏎
  ```
  That's 5 tokens before the text and 5 after; the last ones say "the assistant writes now".
- **The system prompt, tool definitions and all history** are resent, and take space, on every call.
- **The answer** takes space in the same window: to pick each next token, the model reads everything
  so far, including its own answer.

In Ollama's response, `prompt_eval_count` is the input tokens actually read (after any cut),
`eval_count` the tokens written, and `prompt_eval_cached_count` the input tokens reused from the
previous call (same beginning, so no need to read them again).

**The experiment.** The lab puts a secret at the start of a 4,283-token text (secret, 300 filler notes
such as "Note 17: On day 17, the river was calm.", then the question), and compares the text's own
token count with what the model read:

| `numCtx` | Tokens read | Reply (the secret was 4417) | Secret found |
|---|---|---|---|
| 8192 | 4,293 = 4,283 + 10 template tokens | "4417" | yes |
| 4096 | 2,050 = 2,048 + 2 | "158" | no |
| 2048 | 1,026 = 1,024 + 2 | "1" | no |
| 1024 | 514 = 512 + 2 | "266" | no |

**How Ollama cuts.** When the input doesn't fit, Ollama keeps the first 2 tokens and the **last half of
the window**, and drops everything in between. The other half stays free for the answer. (The "half
plus 2" is measured, as in the table; the 2 kept tokens are most likely the template's opening markers,
which Ollama keeps so the model still sees a well-formed start.) With 2048:

```
kept: [2 start tokens]   dropped: secret + notes 1 to about 230   kept: [last 1,024 tokens: notes ~230-300 + question]
```

The question survived because it was at the end; the secret at the start didn't. And the wrong replies
"158" and "266" are note numbers from the part the model *could* see: asked for a code it never saw,
it confidently picked a number that was there.

- **Nothing warns you.** Ollama silently dropped the start of the input and the model answered anyway.
  Paid APIs return an error instead (Claude's window is 1M tokens on current models), and every token
  in the window is billed on every call. Either way, the app must manage what goes in: that's why step 1
  limits the history (without it, a long chat would silently lose its oldest messages, such as where
  you told it your name), and why RAG (step 7) sends only the relevant parts.
- **Where things go matters.** A cut drops the start, after the first few tokens; the end, with the
  question, survives. Keep inputs small rather than relying on that.
- **A bigger window costs memory.** The model file is 4.9 GB, but loaded with a 32,768-token window it
  took 9.2 GB (`ollama ps`): space is reserved for every token of context.
- **Long isn't the same as understood.** Even when everything fits, details in the middle of a long
  input are found less reliably than those at the start or end.

### Parameters and quantization

A model is a large set of numbers, its **parameters** (or *weights*), learned in training. Every token
passes through all of them. From `GET /api/lab/model` (Ollama's `/api/show`):

| | `llama3.1:8b` |
|---|---|
| Parameters | 8,030,261,312 ("8B") |
| Layers | 32, each 4,096 numbers wide |
| Vocabulary | 128,256 tokens |
| Quantization | Q4_K_M: about 4.9 bits per parameter |
| File size | 4.92 GB (about 16 GB at 16 bits) |
| Speed here | reads about 180 tokens/s, writes about 49 tokens/s |

- **Quantization** stores each parameter with fewer bits: 16 bits → about 4.5 to 5. The file is about
  3× smaller and faster, and a little less accurate. That's how an 8B model runs on a laptop.
- **Bigger models** know more and reason better, but need more memory and are slower. Rough guide for
  memory: parameters × bits ÷ 8, plus the context. Step 5 compares sizes.
- **Reading is faster than writing.** The prompt is processed in parallel; the answer is written one
  token at a time, each needing a pass through all 8 billion parameters. That's also why output tokens
  cost more than input tokens on paid APIs.

### Model licenses

"Open" models are free to download, but each has a license that says how it may be used. Read it with
`ollama show <model> --license`.

**Llama 3.1 Community License** (checked against the text Ollama shows):
- Use, change and build products with it, including commercially.
- If you **distribute** the model or a product containing it: include the license, show "Built with
  Llama", and keep the attribution notice. A model trained or fine-tuned with Llama (or its outputs)
  must have a name starting with "Llama".
- Follow Meta's Acceptable Use Policy.
- Services with more than 700 million monthly active users (as of the release date) need a separate
  license from Meta.

**Other families** use different licenses, and they can differ between versions and sizes of the same
family:
- Some use standard open-source licenses such as **Apache 2.0** or **MIT**: use, change and
  redistribute freely, keeping the copyright and license notices.
- Others, like Llama and Gemma, have their **own terms** with use policies.

Check the specific model's license before building on it.

**For this project:** the repo contains no model files. Ollama downloads them to each machine, so the
repo distributes nothing of Llama. An app *shipped* with a model inside, or a fine-tuned model shared
with others, would have to meet the license's distribution terms.

### In Python

```python
import httpx, math

def ollama(path, **body):
    return httpx.post(f"http://localhost:11434{path}", json=body, timeout=300).json()

# Tokens: raw text, one output token, read the count (minus the start token)
n = ollama("/api/generate", model="llama3.1:8b", prompt="Hello world", raw=True,
           stream=False, options={"num_predict": 1})["prompt_eval_count"] - 1

# Next-token probabilities
r = ollama("/api/chat", model="llama3.1:8b", stream=False, logprobs=True, top_logprobs=5,
           messages=[{"role": "user", "content": "The capital of France is"}],
           options={"temperature": 0, "num_predict": 10})
for step in r["logprobs"]:
    print([(c["token"], round(math.exp(c["logprob"]) * 100, 1)) for c in step["top_logprobs"]])

# Claude: free token count (pip install anthropic)
from anthropic import Anthropic
print(Anthropic().messages.count_tokens(model="claude-haiku-5-5",
      messages=[{"role": "user", "content": "Hello world"}]).input_tokens)
```

Hugging Face's `transformers` library shows the same things directly, without Ollama: the tokenizer
(`AutoTokenizer`), and the model's output scores for every vocabulary token.


---

## 5. Multiple models

**What it is.** There are many model families (Llama, Qwen, Gemma, Mistral, DeepSeek, ...), each in
several sizes. Using more than one lets you pick the cheapest model that is good enough for a task, and
see what size, training and "thinking" change. The app needs one way to talk to all of them.

### The OpenAI-compatible API: one format for many servers

OpenAI's *Chat Completions* request (`POST /v1/chat/completions`) became the common format of the
industry. Ollama, LM Studio, vLLM and llama.cpp speak it, and so do many hosted providers (DeepSeek,
Groq, Together, OpenRouter, Mistral, Google Gemini through a compatibility endpoint). Code written
for it reaches any of them by changing the base URL and the API key.

**"OpenAI-compatible" names the format, not the destination.** Here the requests go to Ollama on this
machine (`http://localhost:11434/v1`): no key, no cost, nothing sent to OpenAI.

```
POST /v1/chat/completions
{"model": "llama3.2:1b", "messages": [{"role": "user", "content": "What is 37 * 43?"}],
 "temperature": 0, "tools": [...], "reasoning_effort": "low", "response_format": {...}}

→ {"choices": [{"message": {"role": "assistant", "content": "...", "tool_calls": [...]},
               "finish_reason": "stop"}],
   "usage": {"prompt_tokens": 39, "completion_tokens": 2, "total_tokens": 41}}
```

(OpenAI has a newer format, the *Responses* API, but Chat Completions is the one other servers copy.)

### Two doors, one server

Ollama also has its own API (`/api/chat`, `/api/show`, ...). The app uses the standard door for every
text it generates, and Ollama's own door only where the standard has nothing:

| Need | Standard (`/v1`) | Ollama's own (`/api`) | So the app uses |
|---|---|---|---|
| Chat, tools, structured output, thinking | ✅ | ✅ | standard |
| Model details: parameters, quantization, license, capabilities | names only (`/v1/models`) | `/api/show`, `/api/tags` | Ollama's: `GET /api/models` |
| What's in memory, unloading | ❌ | `/api/ps`, `keep_alive: 0` | Ollama's: the memory limit |
| Next-token probabilities (`logprobs`) | in OpenAI's standard, not in Ollama's `/v1` | ✅ | Ollama's: the lab |
| Context window size (`num_ctx`) | ❌ (hosted providers fix it) | `options.num_ctx` | Ollama's: the lab; chat returns 400 |
| Timings (loading, reading, writing) | ❌ | `load_duration`, ... | Ollama's: the lab |

The same request in both formats differs in small ways that matter when you write the code:

| | Standard | Ollama's own |
|---|---|---|
| Sampling settings | top level: `"temperature": 0` | nested: `"options": {"temperature": 0}` |
| Tool call arguments | a JSON **string**: `"{\"expression\":\"37 * 43\"}"` | a JSON object |
| A tool result | `{"role": "tool", "tool_call_id": "call_1", ...}` | `{"role": "tool", ...}` (no id) |
| Tokens | `usage.prompt_tokens`, `completion_tokens` | `prompt_eval_count`, `eval_count` |
| Thinking | `reasoning_effort`; the reply's `reasoning` | `think`; the reply's `message.thinking` |
| Structured output | `response_format` | `format` |

### Size: what parameters buy

From real runs at temperature 0, same prompts, same tokenizer (both Llama, 128,256 tokens):

| | `llama3.2:1b` | `llama3.1:8b` |
|---|---|---|
| Parameters | 1.24 billion | 8.03 billion |
| Layers × width | 16 × 2,048 | 32 × 4,096 |
| Quantization | Q8_0 (8.5 bits) | Q4_K_M (4.9 bits) |
| File / in memory | 1.3 GB / 2.6 GB | 4.9 GB / 9.2 GB |
| Writes | about 155 tokens/s | about 50 tokens/s |
| 37 × 43 | 741 ❌ (1591 ✅ with the calculator tool) | 1591 ✅ |
| A sentence into German | wrong article ❌ | correct ✅ |
| Author of *The Remains of the Day* | ✅ | ✅ |
| Bat-and-ball puzzle (5 cents) | 5 cents ✅ | 5 cents ✅ |
| Ringed planets in order from the Sun | Saturn before Jupiter ❌ | Saturn before Jupiter ❌ |
| Sam (a girl), 3 brothers with 2 sisters each: Sam's sisters? (1) | 0 ❌ | 3 ❌ |

- **Small models are fast and cheap, and know less.** Simple facts survive; arithmetic, grammar and
  reasoning go first. A tool makes up for the arithmetic: the model only has to ask.
- **Bigger isn't automatically right.** The 8B got the planet order and the sisters puzzle wrong too.
  Comparing on *your* tasks (roadmap step 9, evaluation) beats a size label.
- **Names like "8B" are approximate**, and some models count differently: a *mixture-of-experts* (MoE)
  model has many parameters but uses only some of them per token, and "effective" sizes such as
  Gemma's `e4b` describe what runs, not what's stored.

### Thinking models

Some models (e.g. Qwen 3.5, Gemma 4, DeepSeek-R1) can write their reasoning before the answer. The
standard asks for it with `reasoning_effort` (`none`, `low`, `medium`, `high`); Ollama returns the
reasoning separately from the answer.

- **It helps on multi-step problems** and costs tokens and time: the reasoning is written token by
  token, like the answer.
- **The app shows it once and doesn't keep it** in the conversation: the next turn sends only the
  answers, so the history doesn't grow with reasoning.
- `GET /api/models` shows which models can think (`capabilities`, `thinkingValues`).

To be measured once `qwen3.5:9b` is pulled: the sisters puzzle with thinking off and on.

### Several models on one machine

A model must be loaded into memory to answer, and loading takes seconds. Ollama keeps a model for 5
minutes after its last use. The app allows at most `models.max-loaded` (2) at once, and before loading
another it unloads the one used longest ago (`ModelMemoryGuard`). A conversation keeps its model, so
an answer never switches model halfway through.

### In Python

```python
from openai import OpenAI   # pip install openai

# The library requires a key; Ollama ignores it. For a hosted provider: its URL and a real key.
client = OpenAI(base_url="http://localhost:11434/v1", api_key="ollama")

for model in ["llama3.2:1b", "llama3.1:8b"]:
    r = client.chat.completions.create(model=model, temperature=0,
        messages=[{"role": "user", "content": "What is 37 * 43? Answer with the number only."}])
    print(model, r.choices[0].message.content, r.usage.prompt_tokens, r.usage.completion_tokens)
```

The earlier Python examples in this file use Ollama's own API (`/api/chat`); both work. Tools,
`response_format` and `reasoning_effort` go in the same `create(...)` call.

---

## 7. RAG

**What it is.** *Retrieval-augmented generation*: before the model answers, the app looks up the
passages of your documents that match the question and puts them in the prompt. The model answers from
them, and can cite them. It's how a model answers about things it was never trained on (your company's
policies, this project's docs, yesterday's notes) without retraining it.

(Step 6, vision, was moved after this step: it needs a model that reads images, not downloaded yet.)

### Embeddings

An **embedding model** turns a text into a vector: a list of numbers (768 for `nomic-embed-text`).
It was trained so that texts with similar meaning get vectors pointing in similar directions.

- **Cosine similarity** compares two directions: 1 = the same, 0 = unrelated, -1 = opposite. In
  practice most texts score between 0.3 and 0.9.
- From `POST /api/lab/embeddings`: "car" / "automobile" 0.91, "cat" / "kitten" 0.84, "cat" /
  "invoice" 0.40. Different words, same meaning, close vectors: that's what keyword search can't do.
- **It measures topic, not truth.** "The meeting moved to Thursday" / "The meeting was not moved": 0.71,
  almost as close as a real paraphrase (0.84). Retrieval finds *related* text; deciding what it says
  is the chat model's job.
- An embedding model is small and fast: `nomic-embed-text` has 137 million parameters (the chat model:
  8 billion), takes 0.3 GB in memory, and embedded 160 chunks in about 3 seconds. It only makes vectors;
  it can't chat.
- **Prefixes.** Some embedding models are trained with a label saying what a text is for:
  `nomic-embed-text` expects `search_query: ` before questions and `search_document: ` before documents.
  Without them, the right chunk came first for 6 questions out of 10 instead of 8.
- **Vectors from different models can't be compared.** Changing the embedding model means embedding
  every document again; the app refuses to mix them.

### Chunking

Documents are split into **chunks** before embedding, because one vector can only hold so much: a
vector for a whole README is a blur of every topic in it.

- This app splits at markdown headings first (a chunk never mixes two sections), then packs paragraphs
  into chunks of about 1,200 characters, repeating the last 200 at the start of the next (*overlap*),
  so a sentence on a boundary is found from both sides.
- Each chunk keeps its **heading path** (`README.md > Configuration`), which is embedded with it and
  shown as the citation.
- **Size is a trade-off**, measured on 10 questions:

| Chunk size | Chunks | First result right | Right one in the top 4 |
|---|---|---|---|
| 400 | 422 | 7 / 10 | 8 / 10 |
| **1,200** | 160 | **8 / 10** | **10 / 10** |
| 3,000 | 103 | 7 / 10 | 10 / 10 |

  Too small and a chunk loses the context that says what it's about; too big and it mixes topics, and
  each question sends more text to the chat model.

### Vector search

The question is embedded, compared with every chunk, and the best *k* (here 4) are kept. This app does
it in a plain list (`InMemoryVectorStore`: about 50 lines): fine for thousands of chunks. **Vector
databases** (pgvector for PostgreSQL, Qdrant, Chroma, ...) do the same with an index, so they don't have
to compare with every chunk, and keep the vectors on disk. The idea is the same.

### Answering with citations

The chat model gets the instructions, the numbered sources, then the question:

```
System: Answer the question using only the numbered sources below. Cite the sources you use like [1]
        or [2] ... If the sources don't contain the answer, say that they don't cover it ...
User:   Sources:
        [1] README.md > Configuration
        <the chunk's text>
        [2] ...
        Question: What is the worst-case cost of one Claude request in this app?
```

- **Temperature 0**: the answer should follow the sources, not vary.
- **"Say when the sources don't cover it"** worked: "What is the capital of France?" was declined,
  although the model knows it.
- **Citations make answers checkable, not correct.** The 8B added a cited claim that misread its
  source. The 1B answered correctly but cited nothing. Checking answers against sources is part of
  evaluation (step 9).
- **Prompt size:** 4 chunks of 1,200 characters made a prompt of about 1,000 tokens.

### Trade-offs

- **Retrieval is the usual weak point.** If the right chunk isn't found, the best model can't answer.
  That's why `POST /api/rag/search` exists: check retrieval before blaming the model.
- **Semantic search misses exact terms** like error codes or names; real systems often combine it with
  keyword search (*hybrid search*).
- **Reranking**: a second, slower pass that re-orders the top results, often with a model that reads
  the question and the chunk together. Planned as the follow-up of this step, with long-term memory.
- **The documents are prompt text**, so a document can contain instructions aimed at the model
  (*prompt injection*): step 8, guardrails.

### In Python

```python
import numpy as np
from openai import OpenAI   # pip install openai numpy

client = OpenAI(base_url="http://localhost:11434/v1", api_key="ollama")

def embed(texts):
    r = client.embeddings.create(model="nomic-embed-text", input=texts)
    v = np.array([d.embedding for d in r.data])
    return v / np.linalg.norm(v, axis=1, keepdims=True)      # length 1: cosine = dot product

chunks = ["At most 2 models are loaded at once.", "Claude costs about $0.004 per request at worst."]
vectors = embed(["search_document: " + c for c in chunks])

question = "How many models can be in memory?"
scores = vectors @ embed(["search_query: " + question])[0]
best = [chunks[i] for i in np.argsort(-scores)[:4]]

sources = "\n\n".join(f"[{i + 1}] {c}" for i, c in enumerate(best))
answer = client.chat.completions.create(model="llama3.1:8b", temperature=0, messages=[
    {"role": "system", "content": "Answer only from the numbered sources and cite them like [1]."},
    {"role": "user", "content": f"Sources:\n\n{sources}\n\nQuestion: {question}"}])
print(answer.choices[0].message.content)
```

Libraries such as LangChain and LlamaIndex package these steps (loaders, splitters, vector stores);
writing them once by hand shows what they do.

