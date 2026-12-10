package com.example.ai101.rag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryVectorStoreTest {

    private static VectorStore.Entry entry(String doc, String text, float... v) {
        return new VectorStore.Entry(doc, doc, doc, text, v);
    }

    @Test
    void findsTheClosestByDirectionNotLength() {
        var store = new InMemoryVectorStore();
        store.add("m", List.of(
                entry("a", "east", 1, 0),
                entry("b", "north-east, long", 10, 10),     // long vector: length doesn't matter
                entry("c", "west", -1, 0)));

        var matches = store.search(new float[]{1, 0.1f}, 2);

        assertEquals(List.of("east", "north-east, long"), matches.stream().map(m -> m.entry().text()).toList());
        assertEquals(0.995, matches.get(0).score(), 0.001);
        assertEquals(-0.995, store.search(new float[]{1, 0.1f}, 3).get(2).score(), 0.001);   // opposite: -1
    }

    @Test
    void removesDocumentsAndRefusesMixingEmbeddingModels() {
        var store = new InMemoryVectorStore();
        store.add("nomic", List.of(entry("a", "x", 1, 0), entry("a", "y", 0, 1), entry("b", "z", 1, 1)));
        assertEquals(2, store.removeDocument("a"));
        assertEquals(1, store.size());

        assertThrows(IllegalArgumentException.class, () -> store.add("other-model", List.of(entry("c", "w", 1, 0))));
        store.clear();
        store.add("other-model", List.of(entry("c", "w", 1, 0)));   // empty again: any model
        assertEquals(1, store.size());
    }

    @Test
    void rejectsVectorsThatCanNotBeCompared() {
        var store = new InMemoryVectorStore();
        store.add("m", List.of(entry("a", "x", 1, 0)));
        assertThrows(IllegalArgumentException.class, () -> store.search(new float[]{1, 0, 0}, 1));
        assertThrows(IllegalArgumentException.class, () -> store.search(new float[]{0, 0}, 1));
    }
}
