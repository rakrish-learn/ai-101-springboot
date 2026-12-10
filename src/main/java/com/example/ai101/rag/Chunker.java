package com.example.ai101.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a document into chunks: first at markdown headings (so a chunk never mixes two sections), then into
 * pieces of at most {@code size} characters. Paragraphs are kept whole when they fit. The last {@code overlap}
 * characters of a chunk are repeated at the start of the next, so a sentence on a boundary is found from both.
 * Headings inside code blocks (```) are not headings.
 */
public final class Chunker {

    /** One piece of a document. {@code section} is the heading path, e.g. "README.md > Multiple models". */
    public record Chunk(String section, String text) {}

    private final int size;
    private final int overlap;

    public Chunker(int size, int overlap) {
        if (size < 100) throw new IllegalArgumentException("rag.chunk-size must be at least 100");
        if (overlap < 0 || overlap >= size / 2) throw new IllegalArgumentException("rag.chunk-overlap must be 0 to half the chunk size");
        this.size = size;
        this.overlap = overlap;
    }

    public List<Chunk> chunk(String title, String text) {
        List<Chunk> chunks = new ArrayList<>();
        List<String> headings = new ArrayList<>();
        StringBuilder section = new StringBuilder();
        boolean inCode = false;
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            if (line.strip().startsWith("```")) inCode = !inCode;
            int level = inCode ? 0 : headingLevel(line);
            if (level > 0) {
                addSection(chunks, path(title, headings), section.toString());
                section.setLength(0);
                while (headings.size() >= level) headings.removeLast();
                while (headings.size() < level - 1) headings.add("");
                headings.add(line.substring(level).strip());
            } else {
                section.append(line).append('\n');
            }
        }
        addSection(chunks, path(title, headings), section.toString());
        return chunks;
    }

    private static int headingLevel(String line) {
        int level = 0;
        while (level < line.length() && line.charAt(level) == '#') level++;
        return level >= 1 && level <= 6 && line.length() > level && line.charAt(level) == ' ' ? level : 0;
    }

    private static String path(String title, List<String> headings) {
        StringBuilder p = new StringBuilder(title);
        for (String h : headings) if (!h.isEmpty()) p.append(" > ").append(h);
        return p.toString();
    }

    /** Packs the section's paragraphs into chunks of at most {@code size} characters. */
    private void addSection(List<Chunk> chunks, String section, String text) {
        if (text.isBlank()) return;
        StringBuilder current = new StringBuilder();
        for (String paragraph : text.strip().split("\n\\s*\n")) {
            paragraph = paragraph.strip();
            if (paragraph.isEmpty()) continue;
            if (!current.isEmpty() && current.length() + 2 + paragraph.length() > size) {
                chunks.add(new Chunk(section, current.toString()));
                current = new StringBuilder(tail(current.toString()));
            }
            if (!current.isEmpty()) current.append("\n\n");
            current.append(paragraph);
            // A paragraph longer than a chunk on its own: cut it at spaces.
            while (current.length() > size) {
                int cut = current.lastIndexOf(" ", size);
                if (cut <= overlap) cut = size;
                chunks.add(new Chunk(section, current.substring(0, cut).strip()));
                current = new StringBuilder(tail(current.substring(0, cut)) + current.substring(cut));
            }
        }
        if (!current.toString().isBlank()) chunks.add(new Chunk(section, current.toString().strip()));
    }

    /** The last {@code overlap} characters, starting at a word. */
    private String tail(String text) {
        if (overlap == 0 || text.length() <= overlap) return overlap == 0 ? "" : text;
        String tail = text.substring(text.length() - overlap);
        int space = tail.indexOf(' ');
        return (space >= 0 ? tail.substring(space + 1) : tail).strip();
    }
}
