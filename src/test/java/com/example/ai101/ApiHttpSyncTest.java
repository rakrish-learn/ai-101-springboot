package com.example.ai101;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps api.http (IntelliJ's HTTP client file) current, like PostmanCollectionSyncTest does for Postman:
 * every endpoint has a request, every request has an endpoint, and every Claude request sits in the PAID
 * section, so none can be run by mistake among the free ones. Reads the file only - no server, no network.
 */
class ApiHttpSyncTest {

    private static final Path FILE = Path.of("api.http");
    /** The header line that starts the Claude section; every Claude request must come after it. */
    private static final String PAID_SECTION = "Claude (PAID";
    /** A request line, e.g. "POST http://localhost:8080/api/chat". */
    private static final Pattern REQUEST = Pattern.compile("^(GET|POST|PUT|PATCH|DELETE) +(?:https?://[^/\\s]+)?(/\\S*)");

    /** One request line: its position in the file and "METHOD /path". */
    private record Request(int line, String endpoint) {}

    private static List<Request> requests() throws Exception {
        assertTrue(Files.exists(FILE), "Missing " + FILE.toAbsolutePath());
        List<String> lines = Files.readAllLines(FILE);
        List<Request> result = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = REQUEST.matcher(lines.get(i));
            if (m.find()) {
                String path = m.group(2).replaceFirst("\\?.*", "");   // ignore any query string
                result.add(new Request(i + 1, m.group(1) + " " + Endpoints.normalize(path)));
            }
        }
        assertFalse(result.isEmpty(), "No requests found in " + FILE);
        return result;
    }

    @Test
    void everyEndpointHasARequestAndEveryRequestHasAnEndpoint() throws Exception {
        Endpoints.assertInSync(Endpoints.fromControllers(), requests().stream().map(Request::endpoint).toList(), "api.http");
    }

    @Test
    void claudeRequestsOnlyInThePaidSection() throws Exception {
        List<String> lines = Files.readAllLines(FILE);
        int paidStart = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("###") && lines.get(i).contains(PAID_SECTION)) {
                paidStart = i + 1;
                break;
            }
        }
        assertTrue(paidStart > 0, "api.http needs a '### ---------- " + PAID_SECTION + " ...' section header");
        final int start = paidStart;
        List<Request> early = requests().stream()
                .filter(r -> r.endpoint().contains("/api/claude/") && r.line() < start)
                .toList();
        assertTrue(early.isEmpty(), "Claude (paid) requests above the PAID section in api.http: " + early);
    }
}
