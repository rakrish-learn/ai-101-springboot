# AI engineering concepts, as built in this project

One section per concept: what it is, how this project does it, the trade-offs, and how you'd do it in
Python. It grows with each step of the [AI-101 roadmap](ROADMAP.md), which has the full plan and the
later levels.

| # | Concept | Status |
|---|---|---|
| - | [Tool calling](#tool-calling) | built |
| - | [Seeing the model traffic](#seeing-the-model-traffic) | built |
| 1 | [Conversation memory](#1-conversation-memory) | built |
| 2 | Prompt engineering | next |
| 3 | Structured output | |
| 4 | LLM fundamentals review | |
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
