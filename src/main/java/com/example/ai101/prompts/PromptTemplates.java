package com.example.ai101.prompts;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;

/** All templates in src/main/resources/prompts/*.txt, read once at startup. */
@Component
public class PromptTemplates {

    private final Map<String, PromptTemplate> templates = new TreeMap<>();

    public PromptTemplates() {
        try {
            for (Resource file : new PathMatchingResourcePatternResolver().getResources("classpath:prompts/*.txt")) {
                String name = file.getFilename().replaceFirst("\\.txt$", "");
                templates.put(name, PromptTemplate.parse(name, file.getContentAsString(StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the prompt templates", e);
        }
    }

    public Collection<PromptTemplate> all() {
        return templates.values();
    }

    /** @throws PromptTemplateNotFoundException no such template (404) */
    public PromptTemplate get(String name) {
        PromptTemplate template = templates.get(name);
        if (template == null) throw new PromptTemplateNotFoundException(name, templates.keySet());
        return template;
    }
}
