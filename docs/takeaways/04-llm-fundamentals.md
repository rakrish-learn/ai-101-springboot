# Takeaways: step 4, LLM fundamentals

A revision sheet for [AI-101](../ROADMAP.md) step 4. The full explanations are in
[concepts.md, section 4](../concepts.md#4-llm-fundamentals); the experiments are the
[lab endpoints](../../README.md#llm-fundamentals-lab), in `src/main/java/com/example/ai101/ollama/lab/Lab.java`.
All numbers are from real runs of `llama3.1:8b` on an M4 Pro.

## The 10 key takeaways

| # | Takeaway | Evidence from the lab |
|---|---|---|
| 1 | Models read **tokens**, not words or letters | "The quick brown fox jumps over the lazy dog." = 9 words, 10 Llama tokens |
| 2 | Every model family has **its own tokenizer** | The same sentence was 18 Claude tokens; Japanese + emoji: 7 Llama vs 17 Claude |
| 3 | A model only ever **predicts the next token**, with a probability for each candidate | "The capital of France is" → first token "The" 55%, "..." 23%, "Paris" 22% |
| 4 | **Hallucination** is a likely-sounding guess, not a lookup gone wrong | Library question: "185" had 8%; at temperature 1.0, 3 of 6 answers were invented years (1858, 1896, 1849) |
| 5 | Made-up things are refused more often than **real but obscure** facts | "Nobel Prize in Underwater Chess" was always refused |
| 6 | **Temperature** reshapes the probabilities before a token is picked | Coffee shop names: 1 distinct at 0 and 0.7, 3 at 1.5 |
| 7 | The **context window** holds input *and* output, together | 4,283 text tokens + 10 template tokens = 4,293 read |
| 8 | A too-small window **cuts silently**, and the model answers anyway | `num_ctx` 2048: read 1,026 of 4,283, lost the secret, answered "1" |
| 9 | **Quantization** makes big models fit on a laptop | 8.03 B parameters × 4.9 bits = 4.92 GB, instead of about 16 GB at 16 bits |
| 10 | "Open" models still have **licenses** | Llama 3.1: commercial use allowed; distributing it needs the license, "Built with Llama", and the attribution notice |

## Topic by topic

### Tokens
- A tokenizer splits text into pieces from a fixed vocabulary (Llama 3.1: 128,256 tokens).
- Common English words are 1 token; code, rare words, other languages and emoji take more.
- Tokens are the unit of **limits** (context window), **speed** (tokens/s) and **price** (per million).
- Count with the model's own tokenizer. Ollama: `raw` mode + `prompt_eval_count`, minus 1 start token.
  Claude: the free `count_tokens` endpoint, minus about 8 framing tokens.
- `characters` and `words` in the lab are counted by the app, not the model. "Words" fails for
  languages without spaces, which is part of why models use tokens.

### Next-token prediction and logprobs
- Writing = repeat: score every vocabulary token → pick one → append → score again, until an
  end-of-turn token.
- `logprob` = the log of the chosen token's probability; `top_logprobs` = the top N candidates there.
- Convert: probability = e^logprob. 0 → 100%, -0.69 → 50%, -2.3 → 10%, -4.6 → 1%.
- An empty candidate (no `bytes`) is the end-of-turn token: the chance of stopping right there. (In a
  direct test, after "Paris" the candidates were "." 90%, the end-of-turn token 9%, "!" 1%.)
- Claude's API doesn't return logprobs; Ollama and OpenAI-compatible APIs do.

### Hallucination
- No fact store is checked: the model continues with what sounds likely.
- A low-probability token is a warning sign, not proof; models can be confidently wrong.
- Defences: give it the facts (RAG, step 7), allow "I don't know", low temperature for facts, and
  measure (evaluation, step 9).

### Temperature
- 0 = always the top token (repeatable). Above 1 = flatter odds, unlikely tokens win more often.
- When one answer dominates, temperature changes little (all the coffee shops were "Brewed Awakening ...").
- When the model is unsure, temperature changes the *facts* (the invented years).
- `top_p` keeps only the top tokens up to that total probability. Current Claude models reject both;
  *effort* replaced them.

### Context window
- **What counts:** chat template + system prompt + tool definitions + history + the new message +
  the answer being written. The app's own request fields don't.
- **Ollama:** the default here is 32,768 (`ollama ps`); `options.num_ctx` changes it.
- **When the input is too long, Ollama** keeps the first 2 tokens and the last half of the window
  (measured: 514, 1,026, 2,050 for windows of 1024, 2048, 4096), drops the rest, and gives no warning.
  The only sign: `prompt_eval_count` is lower than the input's size.
- **Claude** returns an error instead of cutting, and bills every token in the window on every call.
- A bigger window costs memory: the 4.9 GB model used 9.2 GB loaded with a 32,768-token window.
- What apps do: limit history (step 1), send only relevant parts (RAG, step 7), count tokens, put the
  question at the end.

### Parameters, quantization, speed
- Parameters (weights) = the numbers learned in training; every token passes through all of them.
- Quantization (Q4_K_M) stores each in about 4.5 to 5 bits instead of 16: about 3× smaller, a little
  less accurate.
- Reading the prompt is fast (processed at once, about 180 tokens/s here); writing is slow (one token
  at a time, about 49 tokens/s). That's why output tokens cost more on paid APIs.
- A GPU (such as Apple Silicon's) does the work in parallel; without one, roughly 10 to 20× slower.

### Licenses
- Read one with `ollama show <model> --license`.
- Llama 3.1: use and build with it, also commercially; distributing it needs the license,
  "Built with Llama", and the attribution notice. Models made with it must have names starting with
  "Llama". Follow the Acceptable Use Policy. Services with over 700 million monthly users need Meta's
  permission.
- Other families use Apache 2.0, MIT or their own terms, which can differ between versions and sizes.
- This repo distributes no model files; Ollama downloads them on each machine.

## Myths vs facts

| Myth | Fact |
|---|---|
| The model looks facts up | It predicts likely tokens; facts only come out if they're likely |
| The model knows when it doesn't know | It answered "158" with no doubt, for a code it never saw |
| A confident answer is a correct one | Three different invented years, each stated confidently |
| More context is always better | Too much is cut silently (Ollama) or costs more on every call (Claude) |
| Temperature 0 makes answers correct | It makes them repeatable; a repeatable answer can still be wrong |
| Tokens are words | 9 words were 10 tokens for Llama and 18 for Claude |
| Valid JSON means correct data | Step 3: "next Tuesday" became a valid but wrong date |
| Open models have no rules | Each has a license, with conditions for distribution |

## Numbers worth remembering

| | |
|---|---|
| English text, Llama | about 4.4 characters per token |
| logprob → probability | e^logprob (−0.69 = 50%) |
| Memory for a model | parameters × bits ÷ 8, plus memory for the context |
| `llama3.1:8b` | 8.03 B parameters, 4.92 GB file, 131,072-token maximum context |
| Speed on an M4 Pro | reads about 180 tokens/s, writes about 49 tokens/s |
| Ollama's cut | keeps the last half of the window + 2 tokens |

## Try it again

Requests are in Postman (the "Lab: ..." requests) and in `api.http` ("LLM fundamentals lab").

| Request | Look for |
|---|---|
| `POST /api/lab/tokens` | Characters per token for English vs code vs Japanese; Llama vs Claude |
| `POST /api/lab/next-tokens`, France | The three ways to start the answer; an empty candidate (the end-of-turn token) near the end |
| `POST /api/lab/next-tokens`, library | The first token's candidates: "185" is a year about to be invented |
| `POST /api/lab/temperature`, library | Refusals at 0; invented years at 1.0 |
| `POST /api/lab/context`, 8192 vs 2048 | `tokensRead` vs `textTokens`; the wrong `reply` is a number from the visible part |
| `GET /api/lab/model` | Bits per parameter; reading vs writing speed |

## Test yourself

<details><summary>1. Why can the same text cost a different number of tokens on Llama and Claude?</summary>

Each model family has its own tokenizer and vocabulary, so it splits text into different pieces.
</details>

<details><summary>2. A logprob is -2.3. How likely was that token?</summary>

About 10% (e^-2.3 ≈ 0.10).
</details>

<details><summary>3. Why did the model answer "158" when asked for the secret code?</summary>

The start of the text, with the code, was cut because the window was too small. The model never saw
the code, so it picked a likely-looking number from what it could see: a note number.
</details>

<details><summary>4. How can you tell that Ollama cut the input?</summary>

`prompt_eval_count` (tokens read) is lower than the input's real token count. There's no error.
</details>

<details><summary>5. Why did temperature 0 never invent a year, but 1.0 did?</summary>

At 0 the top token always wins, and the top token started a refusal. At 1.0 lower-probability
tokens can win, such as the 8% "185".
</details>

<details><summary>6. Why does the model take 9.2 GB of memory when the file is 4.9 GB?</summary>

Memory is reserved for the context window (32,768 tokens by default here), on top of the weights.
</details>

<details><summary>7. Why is writing slower than reading?</summary>

The prompt is processed all at once; the answer is written one token at a time, each needing a pass
through all the parameters.
</details>

<details><summary>8. What happens when you send Claude more than its context window?</summary>

The request fails with an error. Nothing is cut silently, but everything that does fit is billed on
every call.
</details>
