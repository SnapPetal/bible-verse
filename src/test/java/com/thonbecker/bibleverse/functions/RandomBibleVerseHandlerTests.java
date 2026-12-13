package com.thonbecker.bibleverse.functions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thonbecker.bibleverse.functions.RandomBibleVerseHandler.IndexedVerse;
import com.thonbecker.bibleverse.model.RandomBibleVerseResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RandomBibleVerseHandlerTests {
    private static RandomBibleVerseHandler handler;

    @BeforeAll
    static void loadBible() {
        handler = new RandomBibleVerseHandler();
    }

    @Test
    void indexesAllFiveTranslationsWithExpectedCoverage() {
        List<IndexedVerse> verses = handler.indexedVerses();
        assertEquals(31086, verses.size());

        for (String fullCoverageKey : List.of("BSB", "ASV", "FBV", "Greek")) {
            List<String> missing = verses.stream()
                    .filter(verse -> !verse.translations().containsKey(fullCoverageKey))
                    .map(verse -> verse.book() + " " + verse.chapter() + ":" + verse.number())
                    .toList();
            assertEquals(List.of(), missing, "Missing verses in " + fullCoverageKey);
        }

        List<String> missingWeb = verses.stream()
                .filter(verse -> !verse.translations().containsKey("WEB"))
                .map(verse -> verse.book() + " " + verse.chapter() + ":" + verse.number())
                .toList();
        assertEquals(List.of("Romans 16:25", "Romans 16:26", "Romans 16:27"), missingWeb);

        for (IndexedVerse verse : verses) {
            verse.translations()
                    .forEach((version, text) -> assertFalse(
                            text.isBlank(),
                            version + " blank at " + verse.book() + " " + verse.chapter() + ":" + verse.number()));
        }
    }

    @Test
    void returnsAllTranslationsByDefault() {
        RandomBibleVerseResponse response = handler.apply(Map.of());

        assertTrue(handler.indexedVerses().stream()
                .anyMatch(verse -> verse.book().equals(response.book())
                        && verse.chapter().equals(response.chapter())
                        && verse.number().equals(response.verse())));
        assertTrue(response.text().containsKey("BSB"));
        assertTrue(response.text().containsKey("ASV"));
        assertTrue(response.text().containsKey("FBV"));
        assertTrue(response.text().containsKey("Greek"));
        assertFalse(response.text().get("BSB").isBlank());
    }

    @Test
    void filtersTranslationsFromQueryStringParameters() {
        Map<String, Object> event = Map.of("queryStringParameters", Map.of("versions", "web,asv,fbv,greek"));

        RandomBibleVerseResponse response = handler.apply(event);

        assertTrue(response.text().containsKey("ASV"));
        assertTrue(response.text().containsKey("FBV"));
        assertTrue(response.text().containsKey("Greek"));
        assertFalse(response.text().containsKey("BSB"));
    }

    @Test
    void supportsSingleVersionAndRawQueryStringFallback() {
        Map<String, Object> singleEvent = Map.of("queryStringParameters", Map.of("version", "Greek"));
        RandomBibleVerseResponse single = handler.apply(singleEvent);
        assertEquals(List.of("Greek"), List.copyOf(single.text().keySet()));

        Map<String, Object> rawEvent = Map.of("rawQueryString", "versions=BSB%2CFBV");
        RandomBibleVerseResponse raw = handler.apply(rawEvent);
        assertEquals(List.of("BSB", "FBV"), List.copyOf(raw.text().keySet()));
    }

    @Test
    void fallsBackToAllVersionsWhenUnknownRequested() {
        assertEquals(
                RandomBibleVerseHandler.availableVersions(),
                RandomBibleVerseHandler.parseRequestedVersions(
                        Map.of("queryStringParameters", Map.of("versions", "UNKNOWN"))));
        assertEquals(RandomBibleVerseHandler.availableVersions(), RandomBibleVerseHandler.parseRequestedVersions(null));
    }

    @Test
    void omitsMissingTranslationFromResponse() {
        IndexedVerse partial = new IndexedVerse("Romans", "16", "25", Map.of("BSB", "BSB text", "Greek", "Greek text"));

        RandomBibleVerseResponse response = handler.toResponse(partial, List.of("BSB", "WEB", "Greek"));

        assertEquals(List.of("BSB", "Greek"), List.copyOf(response.text().keySet()));
    }
}
