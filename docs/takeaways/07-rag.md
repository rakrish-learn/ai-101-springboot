# Takeaways: step 7, RAG

A revision sheet for [AI-101](../ROADMAP.md) step 7 (the core; reranking and long-term memory come
next). The full explanations are in [concepts.md, section 7](../concepts.md#7-rag); the endpoints are in
the [README](../../README.md#rag-answers-from-documents), the code in `src/main/java/com/example/ai101/rag/`.
All numbers are from real runs of `nomic-embed-text` and `llama3.1:8b` on an M4 Pro, over this
project's own docs (7 files, 160 chunks).

## The 10 key takeaways

| # | Takeaway | Evidence from this project |
|---|---|---|
| 1 | RAG answers from **your documents**, not the model's training | The office plant "Gerald, watered on Mondays" came from an added note, cited [1] |
| 2 | An **embedding** is a vector; similar meaning = similar direction | "car" / "automobile" 0.91, "cat" / "kitten" 0.84, "cat" / "invoice" 0.40 |
| 3 | Embeddings measure **topic, not truth** | "The meeting moved to Thursday" / "...was not moved": 0.71, near a true paraphrase (0.84) |
| 4 | An embedding model is **small and fast** | 137 M parameters, 0.3 GB in memory, 160 chunks in about 3 s |
| 5 | Follow the model's **prefixes** | Without `search_query:` / `search_document:`, the right chunk came first 6 times in 10 instead of 8 |
| 6 | **Chunk size** is a trade-off | 400 characters: right chunk in the top 4 for 8/10; 1,200: 10/10; 3,000: 10/10 but longer prompts |
| 7 | **Check retrieval separately** from the answer | `POST /api/rag/search` shows what was found, with scores, without the chat model |
| 8 | Telling the model to **admit gaps** works | "What is the capital of France?" → "the provided sources don't cover it" |
| 9 | A **citation isn't proof** | The 8B added a cited claim that misread its source ("the default system prompt is empty [1]") |
| 10 | **Smaller models follow the format less** | `llama3.2:1b` answered correctly with no citation |

## Topic by topic

### The pipeline
- **Index once:** split → embed each chunk → store the vectors.
- **Per question:** embed the question → find the closest chunks → prompt with numbered sources →
  answer with citations.
- Two models in memory: the embedding model (0.3 GB) and the chat model (9.2 GB), exactly the 2-model
  limit.

### Embeddings
- `nomic-embed-text`: 768 numbers per text, 2,048-token context, Apache 2.0.
- Cosine similarity: vectors scaled to length 1, then a dot product. 1 = same direction.
- Vectors from different embedding models can't be compared: change the model, re-embed everything.

### Chunking
- Split at headings first, then about 1,200 characters with 200 overlapping.
- Keep the heading path with each chunk: it helps retrieval and is the citation.
- Too small loses context; too big blurs topics and lengthens the prompt.

### Vector search
- Compare the question with every chunk, keep the top *k* (4).
- A list is fine for thousands of chunks; vector databases add an index and storage on disk.

### Answering
- System prompt: only from the sources, cite [n], say when they don't cover it. Temperature 0.
- About 1,000 prompt tokens for 4 chunks of 1,200 characters.
- Weak points: retrieval misses, exact terms (codes, names), and documents that contain instructions
  (prompt injection, step 8).

## Next in this step

- **Reranking:** a second pass that re-orders the top results more carefully.
- **Long-term memory:** the same technique over past conversations.

## One-line summary

Find the right passages, give them to the model with numbers, make it cite them, and still check:
retrieval decides what the model can know, and a citation only makes the answer checkable.
