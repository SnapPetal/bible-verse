package com.thonbecker.bibleverse.functions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thonbecker.bibleverse.functions.RandomBibleVerseHandler.IndexedVerse;
import com.thonbecker.bibleverse.model.RandomBibleVerseResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RandomBibleVerseHandlerTests {
    private static RandomBibleVerseHandler handler;

    @BeforeAll
    static void loadBible() {
        handler = new RandomBibleVerseHandler();
    }

    @Test
    void indexesEveryBsbVerseWithFullGreekAlignment() {
        List<IndexedVerse> verses = handler.indexedVerses();
        assertEquals(31086, verses.size());

        List<String> missingGreek = verses.stream()
                .filter(verse -> verse.greek() == null)
                .map(verse -> verse.book() + " " + verse.chapter() + ":" + verse.number())
                .toList();
        assertEquals(List.of(), missingGreek);

        for (IndexedVerse verse : verses) {
            assertFalse(verse.bsb().isBlank(), verse.book() + " " + verse.chapter() + ":" + verse.number());
            assertFalse(verse.greek().isBlank(), verse.book() + " " + verse.chapter() + ":" + verse.number());
        }
    }

    @Test
    void omitsGreekWhenTheTranslationHasNoMatchingVerse() {
        IndexedVerse gap = new IndexedVerse("3 John", "1", "15", "Peace to you.", null);

        RandomBibleVerseResponse response = handler.toResponse(gap);

        assertEquals("3 John", response.book());
        assertEquals("1", response.chapter());
        assertEquals("15", response.verse());
        assertEquals(List.of("BSB"), List.copyOf(response.text().keySet()));
        assertEquals("Peace to you.", response.text().get("BSB"));
    }

    @Test
    void randomVerseMatchesTheIndex() {
        RandomBibleVerseResponse response = handler.get();

        assertTrue(handler.indexedVerses().stream()
                .anyMatch(verse -> verse.book().equals(response.book())
                        && verse.chapter().equals(response.chapter())
                        && verse.number().equals(response.verse())
                        && verse.bsb().equals(response.text().get("BSB"))));
        assertEquals(List.of("BSB", "Greek"), List.copyOf(response.text().keySet()));
        assertFalse(response.text().get("BSB").isBlank());
        assertFalse(response.text().get("Greek").isBlank());
    }
}
