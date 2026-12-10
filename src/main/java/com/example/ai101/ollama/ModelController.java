package com.example.ai101.ollama;

import com.example.ai101.ollama.ModelsApi.Catalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The installed local models. Ollama's own API: the standard one lists names only. Free. */
@RestController
@RequestMapping("/api")
public class ModelController {

    private final ModelCatalog catalog;

    public ModelController(ModelCatalog catalog) {
        this.catalog = catalog;
    }

    /** Every installed model: size, parameters, quantization, context, capabilities, license, loaded or not. */
    @GetMapping("/models")
    public Catalog models() {
        return catalog.catalog();
    }
}
