package com.example.ai101.extract;

import com.example.ai101.extract.ExtractApi.TaskView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Lists the extraction tasks and their schemas. Running one is per provider: POST /api/extract/{task}
 * (local, openaicompat/LocalExtractController) or POST /api/claude/extract/{task} (paid).
 */
@RestController
@RequestMapping("/api/extract")
public class ExtractController {

    private final ExtractionTasks tasks;

    public ExtractController(ExtractionTasks tasks) {
        this.tasks = tasks;
    }

    @GetMapping
    public List<TaskView> list() {
        return tasks.all().stream().map(t -> new TaskView(t.name(), t.description(), t.schema())).toList();
    }
}
