package com.example.ai101;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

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
        Set<String> endpoints = controllerEndpoints();
        Set<String> requests = new TreeSet<>(requests(FREE));
        requests.addAll(requests(PAID));

        Set<String> missing = new TreeSet<>(endpoints);
        missing.removeIf(endpoint -> requests.stream().anyMatch(request -> matches(endpoint, request)));
        assertTrue(missing.isEmpty(), "Endpoints with no Postman request - add them to the collection: " + missing);

        Set<String> stale = new TreeSet<>(requests);
        stale.removeIf(request -> endpoints.stream().anyMatch(endpoint -> matches(endpoint, request)));
        assertTrue(stale.isEmpty(), "Postman requests for endpoints that no longer exist: " + stale);
    }

    /**
     * Same method and path, where a path variable ({}) in the endpoint matches any one segment of the request:
     * "POST /api/prompts/{}" matches the request "POST /api/prompts/solve".
     */
    private static boolean matches(String endpoint, String request) {
        String[] e = endpoint.split("/", -1);
        String[] r = request.split("/", -1);
        if (e.length != r.length) return false;
        for (int i = 0; i < e.length; i++) {
            if (!e[i].equals(r[i]) && !e[i].equals("{}")) return false;
        }
        return true;
    }

    @Test
    void claudeRequestsOnlyInThePaidCollection() throws Exception {
        List<String> claudeInFree = requests(FREE).stream().filter(r -> r.contains(CLAUDE_PREFIX)).toList();
        assertTrue(claudeInFree.isEmpty(), "Paid Claude requests in the free collection: " + claudeInFree);

        List<String> notClaudeInPaid = requests(PAID).stream().filter(r -> !r.contains(CLAUDE_PREFIX)).toList();
        assertTrue(notClaudeInPaid.isEmpty(), "Non-Claude requests in the PAID collection: " + notClaudeInPaid);
    }

    /** "POST /api/chat" for every mapping of every @RestController in the app. */
    private static Set<String> controllerEndpoints() throws ClassNotFoundException {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        Set<String> endpoints = new TreeSet<>();
        for (BeanDefinition bean : scanner.findCandidateComponents("com.example.ai101")) {
            Class<?> type = Class.forName(bean.getBeanClassName());
            RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
            String[] prefixes = base == null || base.path().length == 0 ? new String[]{""} : base.path();
            for (Method method : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) continue;
                for (String prefix : prefixes) {
                    // A mapping with no path of its own (e.g. a bare @GetMapping) serves the class path itself.
                    String[] paths = mapping.path().length == 0 ? new String[]{""} : mapping.path();
                    for (String path : paths) {
                        for (var verb : mapping.method()) {
                            endpoints.add(verb.name() + " " + normalize(prefix + path));
                        }
                    }
                }
            }
        }
        assertFalse(endpoints.isEmpty(), "No controller endpoints found - check the package name");
        return endpoints;
    }

    /** Path variables look different on each side: {id} in Spring, {{conversationId}} in Postman. Both become {}. */
    private static String normalize(String path) {
        return path.replaceAll("\\{\\{[^}]*}}", "{}").replaceAll("\\{[^}]*}", "{}");
    }

    /** "POST /api/chat" for every request in a collection, duplicates removed. */
    private static Set<String> requests(Path collection) throws IOException {
        assertTrue(Files.exists(collection), "Missing Postman collection: " + collection.toAbsolutePath());
        List<Map<String, Object>> requests = JsonPath.read(Files.readString(collection), "$..request");
        Set<String> result = new TreeSet<>();
        for (Map<String, Object> request : requests) {
            Object url = request.get("url");
            String raw = url instanceof Map<?, ?> m ? String.valueOf(m.get("raw")) : String.valueOf(url);
            result.add(request.get("method") + " " + normalize(raw.replace("{{baseUrl}}", "")));
        }
        return result;
    }
}
