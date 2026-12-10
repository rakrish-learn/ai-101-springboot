package com.example.ai101.openaicompat;

import com.example.ai101.openaicompat.CompareApi.CompareRequest;
import com.example.ai101.openaicompat.CompareApi.CompareResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** One prompt to 1 or 2 local models, side by side. Free. */
@RestController
@RequestMapping("/api")
public class CompareController {

    private final Comparer comparer;

    public CompareController(Comparer comparer) {
        this.comparer = comparer;
    }

    /** Each model's answer, its thinking, token counts and time. */
    @PostMapping("/compare")
    public CompareResponse compare(@RequestBody CompareRequest request) {
        return comparer.compare(request);
    }
}
