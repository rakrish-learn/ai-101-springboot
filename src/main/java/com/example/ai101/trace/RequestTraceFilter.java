package com.example.ai101.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gives every /api request a short id (e.g. {@code req-a1b2}) that appears on all its log lines,
 * and logs where it starts and ends, with how many model and tool calls it took.
 */
@Component
public class RequestTraceFilter extends OncePerRequestFilter {

    static final String MDC_KEY = "reqId";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        MDC.put(MDC_KEY, "req-" + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x1000, 0x10000)));
        AiTrace.resetCounts();
        long start = System.nanoTime();
        AiTrace.log.info("→ {} {}", request.getMethod(), request.getRequestURI());
        try {
            chain.doFilter(request, response);
        } finally {
            int[] counts = AiTrace.counts();
            AiTrace.log.info("← {} in {}, {} model call(s), {} tool call(s)",
                    response.getStatus(), AiTrace.seconds(System.nanoTime() - start), counts[0], counts[1]);
            AiTrace.resetCounts();
            MDC.remove(MDC_KEY);
        }
    }
}
