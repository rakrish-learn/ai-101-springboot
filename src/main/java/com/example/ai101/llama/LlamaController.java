package com.example.ai101.llama;

import com.example.ai101.api.ChatApi.ChatRequest;
import com.example.ai101.api.ChatApi.ChatResponse;
import com.example.ai101.api.ChatApi.ToolChatResponse;
import com.example.ai101.llama.LlamaChatService;
import com.example.ai101.llama.LlamaToolChatService;
import com.example.ai101.tools.ToolAnswer;
import org.springframework.web.bind.annotation.*;

/** Local Llama through Ollama - the default. Paths without a model name also land here. Free per call. */
@RestController
@RequestMapping("/api")
public class LlamaController {

    private final LlamaChatService chat;
    private final LlamaToolChatService toolChat;

    public LlamaController(LlamaChatService chat, LlamaToolChatService toolChat) {
        this.chat = chat;
        this.toolChat = toolChat;
    }

    @PostMapping({"/llama/chat", "/chat"})
    public ChatResponse chat(@RequestBody ChatRequest request) {
        return new ChatResponse(chat.model(), chat.ask(request.requireMessage()));
    }

    @PostMapping({"/llama/tools/chat", "/tools/chat"})
    public ToolChatResponse toolChat(@RequestBody ChatRequest request) {
        ToolAnswer answer = toolChat.ask(request.requireMessage());
        return new ToolChatResponse(toolChat.model(), answer.text(), answer.toolCalls());
    }
}
