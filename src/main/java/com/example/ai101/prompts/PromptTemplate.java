package com.example.ai101.prompts;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A prompt kept as a file, with {{placeholders}} filled in per request. Keeping prompts out of the code means
 * they can be read, compared and improved on their own, like any other text.
 *
 * @param name        the file name without ".txt"
 * @param description the file's leading "#" lines
 * @param text        the rest of the file: the prompt itself
 */
public record PromptTemplate(String name, String description, String text) {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*}}");

    /** Reads a template file: leading lines starting with "#" describe it, the rest is the prompt. */
    public static PromptTemplate parse(String name, String file) {
        StringBuilder description = new StringBuilder();
        String[] lines = file.replace("\r\n", "\n").split("\n", -1);
        int i = 0;
        while (i < lines.length && lines[i].startsWith("#")) {
            if (!description.isEmpty()) description.append(' ');
            description.append(lines[i].substring(1).trim());
            i++;
        }
        String text = String.join("\n", java.util.Arrays.copyOfRange(lines, i, lines.length)).strip();
        return new PromptTemplate(name, description.toString(), text);
    }

    /** The placeholder names, in the order they first appear. */
    public Set<String> placeholders() {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) names.add(m.group(1));
        return names;
    }

    /**
     * The prompt with every placeholder replaced.
     *
     * @throws IllegalArgumentException a placeholder has no value, or a value matches no placeholder (a typo)
     */
    public String fill(Map<String, String> values) {
        Map<String, String> given = values == null ? Map.of() : values;
        Set<String> missing = new TreeSet<>(placeholders());
        missing.removeIf(n -> given.get(n) != null && !given.get(n).isBlank());
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Template '" + name + "' needs a value for: " + missing
                    + ". Send them as \"values\": {\"name\": \"...\"}.");
        }
        Set<String> unknown = new TreeSet<>(given.keySet());
        unknown.removeAll(placeholders());
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Template '" + name + "' has no placeholder " + unknown
                    + ". Its placeholders are: " + placeholders());
        }
        return PLACEHOLDER.matcher(text).replaceAll(m -> Matcher.quoteReplacement(given.get(m.group(1))));
    }
}
