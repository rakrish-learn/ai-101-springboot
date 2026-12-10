package com.example.ai101.trace;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.function.Supplier;

/**
 * Logs the traffic between this app and the models, to show how the workflow runs.
 * <ul>
 *   <li>INFO: one readable line per step (model call, model reply, tool call).</li>
 *   <li>DEBUG: also the full JSON sent to and received from the model.</li>
 * </ul>
 * Turn it up or down with {@code logging.level.ai.trace} in application.properties.
 * Never pass headers or credentials to it: only message bodies are logged.
 */
public final class AiTrace {

    /** One logger for all model traffic, named {@code ai.trace} so it's easy to switch on and off. */
    public static final Logger log = LoggerFactory.getLogger("ai.trace");

    private static final int PREVIEW_CHARS = 200;
    private static volatile int maxJsonChars = 0;

    /** Per-request counters, for the summary line {@link RequestTraceFilter} prints at the end. */
    private static final ThreadLocal<int[]> COUNTS = ThreadLocal.withInitial(() -> new int[2]);

    private AiTrace() {}

    static void setMaxJsonChars(int max) {
        maxJsonChars = Math.max(0, max);
    }

    /** Count a call to a model in the current request. */
    public static void modelCall() {
        COUNTS.get()[0]++;
    }

    /** Count a tool run in the current request. */
    public static void toolCall() {
        COUNTS.get()[1]++;
    }

    static int[] counts() {
        return COUNTS.get();
    }

    static void resetCounts() {
        COUNTS.remove();
    }

    /** Logs pretty JSON at DEBUG. The supplier only runs when DEBUG is on, so INFO mode pays nothing. */
    public static void debugJson(String label, Supplier<String> json) {
        if (log.isDebugEnabled()) {
            log.debug("{}\n{}", label, cut(json.get(), maxJsonChars));
        }
    }

    /** A short one-line quote of model text for INFO lines. */
    public static String preview(String text) {
        if (text == null) return "\"\"";
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return "\"" + cut(oneLine, PREVIEW_CHARS) + "\"";
    }

    public static String seconds(long nanos) {
        return String.format(Locale.ROOT, "%.1f s", nanos / 1e9);
    }

    /** Seconds with one decimal, as a number for response bodies. */
    public static double secondsValue(long nanos) {
        return Math.round(nanos / 1e8) / 10.0;
    }

    private static String cut(String s, int max) {
        if (s == null || max <= 0 || s.length() <= max) return s;
        return s.substring(0, max) + "… (" + (s.length() - max) + " more chars)";
    }
}
