# Roadmap

This project is a hands-on way to learn **AI application engineering**: each step adds one concept to a
working Spring Boot app and explains it. Explanations, trade-offs and Python equivalents for each
finished step are in [concepts.md](concepts.md).

*AI application engineering* means building applications on top of existing models (prompts, tools,
structured output, RAG, agents, evaluation, production), as opposed to training or fine-tuning models.

**Status:** ✅ done · ⏭ next · ⬜ planned

## Principles

- **Free and local by default.** Every step runs on local models through Ollama. Paid APIs (Claude,
  hosted open models) are optional, kept separate, and never a silent fallback.
- **Learn the mechanics, not just a framework.** Features are written by hand first. Frameworks are
  compared against them later (AI-201).
- **Safety and measurement before autonomy.** Guardrails and evaluation come *before* agents: agents
  take actions, so there should be checks and a way to measure behavior first.
- **One step at a time,** each with tests and updated docs (README, Postman, `api.http`, concepts.md).
- **Portable to Python.** Each concept notes its Python equivalent; AI-201 starts by porting the app.

## Before the roadmap: the base app ✅

- Chat with a local model (Ollama) and with Claude, chosen by URL path
- **Tool calling:** calculator and current-time tools, with a tool loop for each provider
- **Traffic logging:** every request and response to the model, with token counts (`ai.trace` logger)
- **Cost limits:** max tool rounds and max output tokens, with the reason for each value
- Postman collections, with Claude in a separate PAID collection, kept in sync by a test
- **Continuous integration:** GitHub Actions runs all tests on every push

## AI-101: building AI apps

### Phase 1: Foundations

| # | Step | What you learn | Status |
|---|---|---|---|
| 1 | **Conversation memory** | Models are stateless: the app stores the history and resends it every turn. History limits, expiry, and why tool calls and results must stay together. | ✅ |
| 2 | **Prompt engineering** | System prompts, prompt templates, temperature, few-shot examples, chain-of-thought ("think step by step"). Learned: current Claude models reject sampling settings (temperature, top_p); *effort* replaced them. | ✅ |
| 3 | **Structured output** | Getting reliable JSON back: schemas, validation, retries. Prompt vs JSON mode vs schema enforcement, on Ollama and Claude. Learned: valid isn't correct. | ✅ |
| 4 | **LLM fundamentals review** | Hands-on: tokens and token counts, next-token prediction and hallucination, temperature experiments, context window limits, parameters and quantization, model licenses. Learned: hallucination is a likely-sounding guess (8% for "185" became an invented year at temperature 1); a too-small context window cuts the start silently. [Takeaways](takeaways/04-llm-fundamentals.md). | ✅ |
| 5 | **Multiple models** | The OpenAI-compatible API as the common interface: all text generation goes through it, Ollama's own API only for model details, memory and the lab. Choosing the model per conversation, a model catalog, side-by-side comparison, at most 2 models in memory, reasoning ("thinking") models. Learned: the 1B is 3× faster but failed arithmetic and grammar, a tool fixed the arithmetic, and the 8B failed the reasoning puzzle too. Qwen 3.5 and Gemma 4 runs to come after downloading. Optional paid hosted models later. [Takeaways](takeaways/05-multiple-models.md). | ✅ |
| 6 | **Multimodal** | Vision models: describe a photo, read a receipt (local). Waits for a model that reads images (qwen3.5:9b or gemma4:e4b), downloaded on a faster network; step 7 goes first. | ⬜ |

### Phase 2: Knowledge

| # | Step | What you learn | Status |
|---|---|---|---|
| 7 | **RAG** | Embeddings, chunking, vector search, citations, reranking. Long-term memory with the same technique. **Core built** (done before step 6, which waits for a model that reads images): embeddings with `nomic-embed-text`, chunking at headings, an in-memory vector store, answers with citations, an embeddings lab. Learned: the prefixes and the chunk size change what's found; a citation isn't proof; embeddings measure topic, not truth (negation barely moves them). [Takeaways](takeaways/07-rag.md). Next in this step: reranking and long-term memory. | ⏭ |

### Phase 3: Quality and safety

| # | Step | What you learn | Status |
|---|---|---|---|
| 8 | **Guardrails** | Input and output checks, prompt injection (including through RAG documents), PII masking, topic limits. OWASP Top 10 for LLM applications as the checklist. | ⬜ |
| 9 | **Evaluation** | Test sets, LLM-as-judge (with a local model), regression runs, comparing models, measuring when "thinking" helps vs what it costs | ⬜ |
| 10 | **Observability** | Traces, token and cost tracking, built on the existing traffic logging | ⬜ |

### Phase 4: Integration

| # | Step | What you learn | Status |
|---|---|---|---|
| 11 | **MCP server** | Exposing this app's tools over the Model Context Protocol, so other AI apps can use them | ⬜ |
| 12 | **MCP client** | Letting the app use tools from external MCP servers | ⬜ |

### Phase 5: Agents

| # | Step | What you learn | Status |
|---|---|---|---|
| 13 | **Workflows, then agents** | Workflow patterns first (prompt chaining, routing, parallel calls, evaluator-optimizer), then agents: reason + act, planning and reflection, multi-step tasks, human approval for actions, tool permissions and sandboxing | ⬜ |
| 14 | **Multi-agent** | A coordinator handing sub-tasks to specialist agents | ⬜ |

### Phase 6: Production

| # | Step | What you learn | Status |
|---|---|---|---|
| 15 | **Production basics** | Streaming responses, retries and rate limits, caching (including Claude prompt caching), model routing and fallback, Docker, a simple chat web page (CI is already set up) | ⬜ |

**Topics spread across steps:**
- **Reasoning:** chain-of-thought (2), thinking models (5), measuring it (9), reason + act (13).
- **Fine-tuning:** explained in concepts.md (when to fine-tune vs prompt vs RAG); hands-on in AI-301.

## Later levels

### AI-201: making it good and reliable
- **Port the app to Python** (FastAPI), as the opening project
- Advanced RAG: hybrid search, reranking, query rewriting, chunking strategies, GraphRAG, agentic RAG
- RAG evaluation (faithfulness, retrieval quality) and context engineering (summarizing, compressing)
- Advanced evaluation and red teaming
- Speech (speech-to-text, text-to-speech) and image generation, locally
- Semantic caching
- Frameworks (LangChain/LangGraph, LlamaIndex, Spring AI, LangChain4j) compared with the hand-written versions

### AI-301: under the hood and customizing models
- Build a tiny GPT from scratch: tokenizer, embeddings, attention, a small training run
- Fine-tuning hands-on with LoRA/QLoRA (e.g. MLX on Apple Silicon)
- Datasets and synthetic data; RLHF/DPO concepts plus a small DPO run; distillation
- Quantization and model formats (GGUF, MLX); running a fine-tuned model in Ollama
- Fine-tuning embedding models

### AI-401: production at scale (LLMOps)
- Model serving: batching, KV cache, speculative decoding (locally with llama.cpp/MLX; GPU cloud is optional and paid)
- LLMOps: prompt and model versioning, evaluation in CI, A/B and canary releases, drift monitoring, feedback loops
- Docker, Kubernetes, GPU autoscaling; cost engineering
- Security and compliance: multi-tenant isolation, PII governance, audit logs, regulations such as the EU AI Act
- Durable, long-running agents and agent memory systems

### AI-501: research and the frontier
- Pretraining and scaling laws; RLHF/RLAIF, constitutional AI, reward models
- Architectures: mixture of experts, state-space models, diffusion language models, long context
- Interpretability: features, sparse autoencoders, probing a small model
- Alignment and safety evaluations
- Computer-use and self-improving agents; reading and reproducing papers
