package com.thonbecker.bibleverse.functions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thonbecker.bibleverse.functions.RandomBibleVerseHandler.IndexedVerse;
import com.thonbecker.bibleverse.model.RandomBibleVerseResponse;
import com.thonbecker.bibleverse.service.FileService;
import java.io.FileInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class RandomBibleVerseHandlerTests {
    private static RandomBibleVerseHandler handler;
    private static FileService fileService;

    @BeforeAll
    static void loadBible() throws Exception {
        fileService = Mockito.mock(FileService.class);
        Mockito.when(fileService.getFile("csb/bible.xml"))
                .thenReturn(new FileInputStream(".infrastructure/lib/data/files/csb/bible.xml"));
        Mockito.when(fileService.getFile("greek/bible.xml"))
                .thenReturn(new FileInputStream(".infrastructure/lib/data/files/greek/bible.xml"));
        handler = new RandomBibleVerseHandler(fileService);
    }

    @Test
    void closesFileServiceAfterStartupLoad() {
        Mockito.verify(fileService).close();
    }

    @Test
    void indexesEveryCsbVerseAndKnownGreekGaps() {
        List<IndexedVerse> verses = handler.indexedVerses();
        assertFalse(verses.isEmpty());

        List<String> missingGreek = verses.stream()
                .filter(verse -> verse.greek() == null)
                .map(verse -> verse.book() + " " + verse.chapter() + ":" + verse.number())
                .toList();
        assertEquals(List.of("3 John 1:15", "Revelation 12:18"), missingGreek);

        for (IndexedVerse verse : verses) {
            assertFalse(verse.csb().isBlank(), verse.book() + " " + verse.chapter() + ":" + verse.number());
            if (verse.greek() != null) {
                assertFalse(verse.greek().isBlank(), verse.book() + " " + verse.chapter() + ":" + verse.number());
            }
        }
    }

    @Test
    void omitsGreekWhenTheTranslationHasNoMatchingVerse() {
        IndexedVerse gap = handler.indexedVerses().stream()
                .filter(verse -> verse.greek() == null)
                .findFirst()
                .orElseThrow();

        RandomBibleVerseResponse response = handler.toResponse(gap);

        assertEquals("3 John", response.book());
        assertEquals("1", response.chapter());
        assertEquals("15", response.verse());
        assertEquals(List.of("CSB"), List.copyOf(response.text().keySet()));
        assertFalse(response.text().get("CSB").isBlank());
    }

    @Test
    void randomVerseMatchesTheIndex() {
        RandomBibleVerseResponse response = handler.get();

        assertTrue(handler.indexedVerses().stream()
                .anyMatch(verse -> verse.book().equals(response.book())
                        && verse.chapter().equals(response.chapter())
                        && verse.number().equals(response.verse())
                        && verse.csb().equals(response.text().get("CSB"))));
        assertFalse(response.text().get("CSB").isBlank());
        if (response.text().containsKey("Greek")) {
            assertEquals(List.of("CSB", "Greek"), List.copyOf(response.text().keySet()));
            assertFalse(response.text().get("Greek").isBlank());
        }
    }
}
