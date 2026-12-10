package com.example.ai101.prompts;

import com.example.ai101.api.ApiExceptionHandler;
import com.example.ai101.openaicompat.OpenAiCompatClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The template files and the /api/prompts endpoints, against a fake Ollama. */
class PromptTemplatesTest {

    private final PromptTemplates templates = new PromptTemplates();

    @Test
    void readsEveryTemplateFile() {
        assertEquals(List.of("classify-sentiment", "classify-sentiment-few-shot", "explain", "solve",
                        "solve-step-by-step", "summarize"),
                templates.all().stream().map(PromptTemplate::name).toList());
        templates.all().forEach(t -> {
            assertFalse(t.description().isBlank(), t.name() + " needs a # description");
            assertFalse(t.placeholders().isEmpty(), t.name() + " has no placeholders");
        });
    }

    @Test
    void fillsPlaceholdersAndRejectsMissingOrUnknownValues() {
        PromptTemplate t = PromptTemplate.parse("demo", "# A demo.\nExplain {{topic}} to {{ audience }}.");
        assertEquals("A demo.", t.description());
        assertEquals(Set.of("topic", "audience"), t.placeholders());
        assertEquals("Explain JVMs to a 12-year-old.", t.fill(Map.of("topic", "JVMs", "audience", "a 12-year-old")));

        var missing = assertThrows(IllegalArgumentException.class, () -> t.fill(Map.of("topic", "JVMs")));
        assertTrue(missing.getMessage().contains("[audience]"));
        assertThrows(IllegalArgumentException.class,
                () -> t.fill(Map.of("topic", "JVMs", "audience", "kids", "tone", "funny")));
        // A value containing $ or \ is inserted as plain text.
        assertEquals("Explain $5 \\o/ to x.", t.fill(Map.of("topic", "$5 \\o/", "audience", "x")));
    }

    @Test
    void runsATemplateAgainstTheLocalModel() throws Exception {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ollama.test/v1");
        MockRestServiceServer ollama = MockRestServiceServer.bindTo(builder).build();
        ollama.expect(requestTo("http://ollama.test/v1/chat/completions"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                        .jsonPath("$.messages[0].content").value("Be brief."))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                        .jsonPath("$.messages[1].content").value(org.hamcrest.Matchers.endsWith("Review: Loved it!\nSentiment:")))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"role":"assistant","content":"positive"}}]}
                        """, MediaType.APPLICATION_JSON));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                        new PromptController(templates, new OpenAiCompatClient(builder.build()), "llama3.1:8b", "Be brief."))
                .setControllerAdvice(new ApiExceptionHandler()).build();

        mvc.perform(get("/api/prompts")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6));
        mvc.perform(post("/api/prompts/classify-sentiment-few-shot").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"values\":{\"text\":\"Loved it!\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("positive"))
                .andExpect(jsonPath("$.system").value("Be brief."));
        mvc.perform(post("/api/prompts/classify-sentiment").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/prompts/no-such-template").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        ollama.verify();
    }
}
