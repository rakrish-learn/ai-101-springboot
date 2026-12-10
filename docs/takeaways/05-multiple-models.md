# Takeaways: step 5, multiple models

A revision sheet for [AI-101](../ROADMAP.md) step 5. The full explanations are in
[concepts.md, section 5](../concepts.md#5-multiple-models); how the code is organized is in
[ARCHITECTURE.md](../ARCHITECTURE.md). All numbers are from real runs on an M4 Pro (48 GB).

## The 10 key takeaways

| # | Takeaway | Evidence from this project |
|---|---|---|
| 1 | The **OpenAI Chat Completions format** is the common language of model servers | Ollama, LM Studio, vLLM, llama.cpp and many hosted providers accept `POST /v1/chat/completions` |
| 2 | **"OpenAI-compatible" is a format, not a destination** | Every request here goes to Ollama on `localhost:11434/v1`: no key, no cost |
| 3 | One format means **switching servers is configuration** | `openaicompat.base-url` + `openaicompat.api-key`; the code stays the same |
| 4 | A server's **own API** still matters for what the standard lacks | Model details, memory, `logprobs`, `num_ctx` and timings come from Ollama's `/api/...` |
| 5 | Formats differ in **small details** that break code | Tool arguments: a JSON string (standard) vs an object (Ollama's own); tool results need a `tool_call_id` |
| 6 | **Smaller models are faster** and know less | 1B: about 155 tokens/s, 2.6 GB in memory; 8B: about 50 tokens/s, 9.2 GB |
| 7 | **Arithmetic, grammar and reasoning** go first in a small model | 37 × 43: 1B said 741, 8B 1591; German: 1B got the article wrong |
| 8 | **Tools make up for weak skills** | With the calculator, the 1B answered 1591 |
| 9 | **Bigger isn't automatically right**: test on your own tasks | Both got the planet order and the sisters puzzle wrong; both got the bat-and-ball puzzle right (5 cents) |
| 10 | **Memory is the limit** on one machine | At most 2 models loaded; the one used longest ago is unloaded first |

## Topic by topic

### The two APIs
- Standard (`/v1/chat/completions`): chat, tools, `response_format`, `reasoning_effort`, `usage`.
- Ollama's own (`/api/...`): `/api/show` (parameters, quantization, license, capabilities), `/api/ps`
  (what's loaded), `keep_alive: 0` (unload), `logprobs`, `options.num_ctx`, timings.
- Sampling settings are top level in the standard (`"temperature": 0`) and nested in Ollama's own
  (`"options": {"temperature": 0}`).
- `logprobs` *is* part of OpenAI's standard; Ollama's `/v1` just doesn't implement it.

### Choosing a model
- `"model"` on `/api/chat` and `/api/tools/chat`; leave it out for `llama3.1:8b`.
- A conversation keeps its model: a different one is a 400.
- A model that isn't installed is a 400 with the fix: `ollama pull <model>`.
- Claude endpoints reject `"model"` with a 400, before any paid call.

### Size and quantization
- `llama3.2:1b`: 1.24 B parameters, 16 layers × 2,048, Q8_0 (8.5 bits), 1.3 GB file.
- `llama3.1:8b`: 8.03 B parameters, 32 layers × 4,096, Q4_K_M (4.9 bits), 4.9 GB file.
- Same tokenizer (128,256 tokens), so the same text is the same number of tokens.
- Mixture-of-experts and "effective" sizes (e.g. Gemma's `e4b`) mean the size label doesn't tell the
  whole story.

### Thinking models
- `reasoning_effort`: `none`, `low`, `medium`, `high`. The reasoning comes back separately.
- Costs tokens and time; helps on multi-step problems.
- Shown once, not kept in the conversation.

### Memory
- A loaded model takes its file plus room for the context.
- Ollama keeps a model 5 minutes after its last use; the app keeps at most 2 and unloads the least
  recently used, and never unloads anything for a model that isn't installed.

## Still to try (after `ollama pull qwen3.5:9b` and `ollama pull gemma4:e4b`)

- The sisters puzzle (answer 1) with thinking off and on: does thinking fix what size didn't?
- Tools across families: does Qwen or Gemma pick tools as well as Llama?
- Tokenizers: the same sentence on Qwen and Gemma, and whether the start-token adjustment in the lab's
  count is right for them.
- The exact name of the thinking field in Ollama's `/v1` replies (the app reads `reasoning`, then
  `reasoning_content`).

## One-line summary

Speak the common format to generate text, use the server's own API only for what the format can't
do, and choose the smallest model that passes your own tests.
