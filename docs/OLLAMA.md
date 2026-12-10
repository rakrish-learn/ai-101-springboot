# Ollama: install, run and manage local models

[Ollama](https://ollama.com) runs open models (Llama, Qwen, Gemma, …) on your own computer and
serves them over a small HTTP API. This app sends its default (free) chat requests to it.

Three things to keep apart:

| Piece | What it is | Example |
|---|---|---|
| **Ollama** | The program that runs models (the "game console") | `/opt/homebrew/bin/ollama` |
| **A model** | A large file of learned numbers (the "game") | `llama3.1:8b`, about 4.9 GB |
| **The Ollama server** | Ollama running in the background, waiting for requests | `http://localhost:11434` |

## 1. Install (once)

macOS, with [Homebrew](https://brew.sh):

```sh
brew install ollama
```

This installs the command-line tool only. Ollama also offers a desktop app with a menu-bar icon, which
includes the same server; use one or the other, not both. For Linux and Windows, see
[ollama.com/download](https://ollama.com/download).

## 2. Start the server

Choose one way:

| Way | Command | When it runs | Stop it |
|---|---|---|---|
| **By hand** | `ollama serve` | Until you close it, log out or restart the computer | `Ctrl+C`, or quit the terminal |
| **At login** | `brew services start ollama` | Always, after every login | `brew services stop ollama` |

- **By hand** uses no resources when you're not working on the project, but you must start it again
  after every restart. Until you do, the app's local-model endpoints return **503**.
- **Don't run both.** They'd compete for port 11434. If you switch to the service, stop any
  hand-started `ollama serve` first.

**Check that it's running:**

```sh
curl -s localhost:11434/api/version     # {"version":"..."} = running; no answer = not running
ollama ps                               # which models are loaded in memory right now
```

## 3. Download a model (once per model)

```sh
ollama pull llama3.1:8b      # the app's default model, about 4.9 GB
```

The app uses whichever model `ollama.model` names in `application.properties`. To try another one, pull
it and change that line; see "Trying other models" below.

## Everyday commands

| Command | What it does |
|---|---|
| `ollama list` | Downloaded models and their sizes |
| `ollama ps` | Models loaded in memory now, and until when |
| `ollama pull <model>` | Download a model, or update it to the latest version |
| `ollama rm <model>` | Delete a model and free its disk space |
| `ollama run <model>` | Chat with a model in the terminal, without the app (`/bye` to exit) |
| `ollama show <model>` | Model details: size, context length, capabilities (e.g. tools) |
| `ollama show <model> --template` | The chat template: how Ollama turns messages, system prompt and tools into the text the model reads |
| `ollama show <model> --license` | The model's license: what you may do with it |
| `ollama --version` | Installed version |
| `brew upgrade ollama` | Update Ollama itself, then restart the server |

## Good to know

- **The first request after a pause is slow.** Ollama loads the model into memory on first use (a few
  seconds), keeps it there for a while (5 minutes by default), then unloads it to free memory. You can
  see this as `load_duration` in the app's DEBUG logs.
- **Where models are stored:** `~/.ollama/models`. Check their size with `du -sh ~/.ollama/models`.
- **Memory needed:** roughly the model's file size, plus some extra for the conversation. A model about
  as large as your free memory will be slow or fail to load.
- **Context window:** Ollama gives each model a context window (`CONTEXT` in `ollama ps`; 32768 here),
  usually smaller than the model's maximum. A longer input is cut from the start without any error.
  A request to Ollama's own API can set its own with `options.num_ctx` (the app's lab does). A bigger window needs more memory: `llama3.1:8b`
  is a 4.9 GB file but used 9.2 GB loaded with a 32768-token window.
- **Everything stays on your machine.** No account is needed, and prompts aren't sent anywhere.
- **Two APIs, one server.** Ollama speaks the OpenAI-compatible format at `/v1` (the app generates all
  text there) and its own format at `/api` (the app uses it for model details, memory and the lab). You
  can call either yourself:
  ```sh
  curl -s localhost:11434/v1/chat/completions \
    -d '{"model":"llama3.1:8b","messages":[{"role":"user","content":"Hi"}]}'
  curl -s localhost:11434/api/chat \
    -d '{"model":"llama3.1:8b","messages":[{"role":"user","content":"Hi"}],"stream":false}'
  ```

## Trying other models

1. Find a model in the [Ollama library](https://ollama.com/library). For `/api/tools/chat`, pick one
   marked as supporting **tools**; for `reasoningEffort`, one marked **thinking**.
2. Check its size against your free memory and disk space. The app keeps at most 2 models in memory
   (`models.max-loaded`).
3. `ollama pull <model>`
4. Send `"model": "<model>"` with a chat request. No restart; `GET /api/models` lists what's installed.
5. To make it the default, set `ollama.model=<model>` in `src/main/resources/application.properties`.

Models used in this project:

| Model | Size | Can | License |
|---|---|---|---|
| `llama3.1:8b` (default) | 4.9 GB | tools | Llama 3.1 Community License |
| `llama3.2:1b` | 1.3 GB | tools | Llama 3.2 Community License: the same terms, plus no rights to its *multimodal* models for individuals and companies based in the EU (end users of a product are not affected) |
| `nomic-embed-text` | 274 MB | embeddings only (137M parameters, 768 numbers per vector) | Apache 2.0 |
| `qwen3.5:9b` (to pull) | about 7 GB | tools, thinking, images | check after pulling |
| `gemma4:e4b` (to pull) | about 7 to 10 GB | tools, thinking, images, audio | check after pulling |

Read any model's license with `ollama show <model> --license`, or in `GET /api/models`.

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| App returns **503** "Ollama not reachable" | The server isn't running | `ollama serve`, or `brew services start ollama` |
| App returns **400** (chat) or **502** (lab) with "run `ollama pull …`" | The model isn't downloaded | `ollama pull <model>` |
| `ollama serve` fails because port 11434 is in use | A server is already running (by hand or as a service) | Use the running one, or stop it first |
| `/api/tools/chat` fails or ignores the tools | The model doesn't support tool calling | Choose a model marked "tools" in the library |
| Very slow answers | Model too big for your memory, or it's loading after a pause | Try a smaller model; the second request is faster |
