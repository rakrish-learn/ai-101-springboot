package com.example.ai101;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps the Postman collections current: fails if a controller endpoint has no Postman request, if a request
 * points at an endpoint that no longer exists, or if a Claude (paid) request ends up in the free collection.
 * Reads the JSON files only - no server, no network.
 */
class PostmanCollectionSyncTest {

    private static final Path FREE = Path.of("ai-101-springboot.postman_collection.json");
    private static final Path PAID = Path.of("ai-101-springboot-claude-PAID.postman_collection.json");
    private static final String CLAUDE_PREFIX = "/api/claude/";

    @Test
    void everyEndpointHasARequestAndEveryRequestHasAnEndpoint() throws Exception {
        Set<String> requests = new TreeSet<>(requests(FREE));
        requests.addAll(requests(PAID));
        Endpoints.assertInSync(Endpoints.fromControllers(), requests, "the Postman collections");
    }

    @Test
    void claudeRequestsOnlyInThePaidCollection() throws Exception {
        List<String> claudeInFree = requests(FREE).stream().filter(r -> r.contains(CLAUDE_PREFIX)).toList();
        assertTrue(claudeInFree.isEmpty(), "Paid Claude requests in the free collection: " + claudeInFree);

        List<String> notClaudeInPaid = requests(PAID).stream().filter(r -> !r.contains(CLAUDE_PREFIX)).toList();
        assertTrue(notClaudeInPaid.isEmpty(), "Non-Claude requests in the PAID collection: " + notClaudeInPaid);
    }

    /** "POST /api/chat" for every request in a collection, duplicates removed. */
    private static Set<String> requests(Path collection) throws IOException {
        assertTrue(Files.exists(collection), "Missing Postman collection: " + collection.toAbsolutePath());
        List<Map<String, Object>> requests = JsonPath.read(Files.readString(collection), "$..request");
        Set<String> result = new TreeSet<>();
        for (Map<String, Object> request : requests) {
            Object url = request.get("url");
            String raw = url instanceof Map<?, ?> m ? String.valueOf(m.get("raw")) : String.valueOf(url);
            result.add(request.get("method") + " " + Endpoints.normalize(raw.replace("{{baseUrl}}", "")));
        }
        return result;
    }
}
