package com.example.ai101.extract;

import com.example.ai101.prompts.PromptTemplate;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;

/**
 * All tasks in src/main/resources/extract/: each NAME.schema.json with its NAME.txt prompt. Read once at startup.
 */
@Component
public class ExtractionTasks {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    // JSON Schema draft 2020-12, with "format" checked too (email, date), not just treated as a comment.
    private static final SchemaRegistry SCHEMAS = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
            builder -> builder.schemaRegistryConfig(SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

    private final Map<String, ExtractionTask> tasks = new TreeMap<>();

    public ExtractionTasks() {
        try {
            for (Resource file : new PathMatchingResourcePatternResolver().getResources("classpath:extract/*.schema.json")) {
                String name = file.getFilename().replaceFirst("\\.schema\\.json$", "");
                String schemaText = file.getContentAsString(StandardCharsets.UTF_8);
                Resource promptFile = new ClassPathResource("extract/" + name + ".txt");
                if (!promptFile.exists()) {
                    throw new IllegalStateException("extract/" + name + ".schema.json has no extract/" + name + ".txt prompt");
                }
                PromptTemplate prompt = PromptTemplate.parse(name, promptFile.getContentAsString(StandardCharsets.UTF_8));
                JsonNode schema = JSON.readTree(schemaText);
                tasks.put(name, new ExtractionTask(name, prompt, schema, SCHEMAS.getSchema(schemaText, InputFormat.JSON)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the extraction tasks", e);
        }
    }

    public Collection<ExtractionTask> all() {
        return tasks.values();
    }

    /** @throws ExtractionTaskNotFoundException no such task (404) */
    public ExtractionTask get(String name) {
        ExtractionTask task = tasks.get(name);
        if (task == null) throw new ExtractionTaskNotFoundException(name, tasks.keySet());
        return task;
    }
}
