package com.example.ai101;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared by the request-file sync tests (Postman, api.http): the app's endpoints, read from the code, and the
 * check that a file of requests matches them. Endpoints and requests are written like "POST /api/chat".
 */
final class Endpoints {

    private Endpoints() {}

    /** Every mapping of every @RestController in the app. */
    static Set<String> fromControllers() throws ClassNotFoundException {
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
                // A mapping with no path of its own (e.g. a bare @GetMapping) serves the class path itself.
                String[] paths = mapping.path().length == 0 ? new String[]{""} : mapping.path();
                for (String prefix : prefixes) {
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

    /** Path variables look different everywhere: {id} in Spring, {{conversationId}} in the files. All become {}. */
    static String normalize(String path) {
        return path.replaceAll("\\{\\{[^}]*}}", "{}").replaceAll("\\{[^}]*}", "{}");
    }

    /**
     * Fails if an endpoint has no request in the file, or a request points at an endpoint that no longer
     * exists. {@code fileName} is only used in the messages.
     */
    static void assertInSync(Set<String> endpoints, Collection<String> requests, String fileName) {
        Set<String> missing = new TreeSet<>(endpoints);
        missing.removeIf(endpoint -> requests.stream().anyMatch(request -> matches(endpoint, request)));
        assertTrue(missing.isEmpty(), "Endpoints with no request in " + fileName + " - add them: " + missing);

        Set<String> stale = new TreeSet<>(requests);
        stale.removeIf(request -> endpoints.stream().anyMatch(endpoint -> matches(endpoint, request)));
        assertTrue(stale.isEmpty(), "Requests in " + fileName + " for endpoints that no longer exist: " + stale);
    }

    /**
     * Same method and path, where a path variable ({}) in the endpoint matches any one segment of the request:
     * "POST /api/prompts/{}" matches the request "POST /api/prompts/solve".
     */
    static boolean matches(String endpoint, String request) {
        String[] e = endpoint.split("/", -1);
        String[] r = request.split("/", -1);
        if (e.length != r.length) return false;
        for (int i = 0; i < e.length; i++) {
            if (!e[i].equals(r[i]) && !e[i].equals("{}")) return false;
        }
        return true;
    }
}
