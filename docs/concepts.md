# AI engineering concepts, as built in this project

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
| 4 | LLM fundamentals review | next |
| 5 | Multiple models, OpenAI-compatible API | |
| 6 | Multimodal (vision) | |
| 7 | RAG | |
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
format, `ollamaDefinition()` builds Ollama's. `tools/ToolRunner` runs whatever the model asks for and turns
any problem into an error result. The loops are in `OllamaToolChatService` and `ClaudeToolChatService`; put
them side by side and only the message format differs.

**Trade-offs.**
- The model decides *when* to call a tool from the description, so write descriptions carefully.
- Each round is another model call: slower and, on paid models, more expensive. Hence
  `*.max-tool-rounds`.
- Small local models are less reliable at picking tools than large hosted ones.

**In Python.** Same loop. Ollama: `POST /api/chat` with a `tools` list (raw HTTP, or the `ollama`
package). Claude: the `anthropic` package, `client.messages.create(..., tools=[...])`, then check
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
| JSON mode | Ollama `format: "json"` | Parseable JSON, any shape |
| Schema (*constrained decoding*) | Ollama `format: <schema>`, Claude `output_config.format` | The shape. While the model writes, tokens that would break the schema aren't allowed. |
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
