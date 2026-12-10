package com.example.ai101.rag;

import com.example.ai101.rag.Chunker.Chunk;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChunkerTest {

    @Test
    void splitsAtHeadingsAndKeepsTheHeadingPath() {
        String doc = """
                Intro text.

                ## Setup
                Install it.

                ### On macOS
                brew install x

                ## Usage
                ```sh
                # not a heading: inside a code block
                run x
                ```
                """;
        List<Chunk> chunks = new Chunker(1200, 200).chunk("README.md", doc);

        assertEquals(List.of("README.md", "README.md > Setup", "README.md > Setup > On macOS", "README.md > Usage"),
                chunks.stream().map(Chunk::section).toList());
        assertEquals("Install it.", chunks.get(1).text());
        assertTrue(chunks.get(3).text().contains("# not a heading"));
    }

    @Test
    void packsParagraphsUpToTheSizeAndOverlaps() {
        String para = "word ".repeat(40).strip();          // 199 characters
        String doc = String.join("\n\n", para + " A", para + " B", para + " C", para + " D");
        List<Chunk> chunks = new Chunker(450, 100).chunk("t", doc);

        assertTrue(chunks.size() >= 2, chunks.toString());
        chunks.forEach(c -> assertTrue(c.text().length() <= 450, c.text().length() + ""));
        // The end of each chunk is repeated at the start of the next.
        for (int i = 1; i < chunks.size(); i++) {
            String previousEnd = chunks.get(i - 1).text().substring(chunks.get(i - 1).text().length() - 20);
            assertTrue(chunks.get(i).text().contains(previousEnd.strip()), "chunk " + i);
        }
        assertTrue(String.join(" ", chunks.stream().map(Chunk::text).toList()).contains(" D"));
    }

    @Test
    void cutsAParagraphLongerThanAChunkAtSpaces() {
        String longParagraph = "alpha beta gamma delta ".repeat(100);   // 2,300 characters, no blank lines
        List<Chunk> chunks = new Chunker(500, 50).chunk("t", longParagraph);

        assertTrue(chunks.size() >= 5);
        chunks.forEach(c -> {
            assertTrue(c.text().length() <= 500);
            assertFalse(c.text().startsWith("lpha"), "cut inside a word: " + c.text());
        });
    }

    @Test
    void rejectsSettingsThatMakeNoSense() {
        assertThrows(IllegalArgumentException.class, () -> new Chunker(50, 0));
        assertThrows(IllegalArgumentException.class, () -> new Chunker(1000, 600));
    }
}
