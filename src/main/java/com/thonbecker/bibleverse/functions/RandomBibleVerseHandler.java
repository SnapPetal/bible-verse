package com.thonbecker.bibleverse.functions;

import com.thonbecker.bibleverse.model.RandomBibleVerseResponse;
import com.thonbecker.bibleverse.service.ConditionalOnRandomVerse;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnRandomVerse
public class RandomBibleVerseHandler implements Function<Map<String, Object>, RandomBibleVerseResponse> {
    private static final TranslationSource PRIMARY_SOURCE = new TranslationSource("BSB", "bible/bsb/bible.xml");
    private static final List<TranslationSource> SECONDARY_SOURCES = List.of(
            new TranslationSource("WEB", "bible/web/bible.xml"),
            new TranslationSource("ASV", "bible/asv/bible.xml"),
            new TranslationSource("FBV", "bible/fbv/bible.xml"),
            new TranslationSource("Greek", "bible/greek/bible.xml"));

    private static final List<String> ALL_VERSIONS = List.of("BSB", "WEB", "ASV", "FBV", "Greek");
    private static final Map<String, String> CANONICAL_VERSIONS = Map.of(
            "bsb", "BSB",
            "web", "WEB",
            "asv", "ASV",
            "fbv", "FBV",
            "greek", "Greek");

    private final List<IndexedVerse> verses;

    private static final List<String> BOOK_NAMES = List.of(
            "Genesis",
            "Exodus",
            "Leviticus",
            "Numbers",
            "Deuteronomy",
            "Joshua",
            "Judges",
            "Ruth",
            "1 Samuel",
            "2 Samuel",
            "1 Kings",
            "2 Kings",
            "1 Chronicles",
            "2 Chronicles",
            "Ezra",
            "Nehemiah",
            "Esther",
            "Job",
            "Psalms",
            "Proverbs",
            "Ecclesiastes",
            "Song of Solomon",
            "Isaiah",
            "Jeremiah",
            "Lamentations",
            "Ezekiel",
            "Daniel",
            "Hosea",
            "Joel",
            "Amos",
            "Obadiah",
            "Jonah",
            "Micah",
            "Nahum",
            "Habakkuk",
            "Zephaniah",
            "Haggai",
            "Zechariah",
            "Malachi",
            "Matthew",
            "Mark",
            "Luke",
            "John",
            "Acts",
            "Romans",
            "1 Corinthians",
            "2 Corinthians",
            "Galatians",
            "Ephesians",
            "Philippians",
            "Colossians",
            "1 Thessalonians",
            "2 Thessalonians",
            "1 Timothy",
            "2 Timothy",
            "Titus",
            "Philemon",
            "Hebrews",
            "James",
            "1 Peter",
            "2 Peter",
            "1 John",
            "2 John",
            "3 John",
            "Jude",
            "Revelation");

    public RandomBibleVerseHandler() {
        try {
            XMLInputFactory factory = createXmlInputFactory();
            Map<String, Map<String, Map<String, Map<String, String>>>> secondaryIndexes = new LinkedHashMap<>();
            for (TranslationSource source : SECONDARY_SOURCES) {
                secondaryIndexes.put(
                        source.key(),
                        indexTranslation(factory, new ClassPathResource(source.resourcePath()).getInputStream()));
            }
            this.verses = indexPrimary(
                    factory, new ClassPathResource(PRIMARY_SOURCE.resourcePath()).getInputStream(), secondaryIndexes);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load Bible XML data", e);
        }
    }

    @Override
    public RandomBibleVerseResponse apply(Map<String, Object> event) {
        List<String> requested = parseRequestedVersions(event);
        IndexedVerse selected = pickRandomVerse(requested);
        return toResponse(selected, requested);
    }

    List<IndexedVerse> indexedVerses() {
        return verses;
    }

    static List<String> availableVersions() {
        return ALL_VERSIONS;
    }

    RandomBibleVerseResponse toResponse(IndexedVerse verse, List<String> requestedVersions) {
        Map<String, String> verseText = new LinkedHashMap<>();
        for (String version : requestedVersions) {
            String text = verse.translations().get(version);
            if (text != null) {
                verseText.put(version, text);
            }
        }
        return new RandomBibleVerseResponse(
                verse.book(), verse.chapter(), verse.number(), Collections.unmodifiableMap(verseText));
    }

    private IndexedVerse pickRandomVerse(List<String> requestedVersions) {
        int size = verses.size();
        for (int attempt = 0; attempt < 8; attempt++) {
            IndexedVerse candidate = verses.get(ThreadLocalRandom.current().nextInt(size));
            if (hasAnyRequested(candidate, requestedVersions)) {
                return candidate;
            }
        }
        for (IndexedVerse candidate : verses) {
            if (hasAnyRequested(candidate, requestedVersions)) {
                return candidate;
            }
        }
        return verses.get(ThreadLocalRandom.current().nextInt(size));
    }

    private static boolean hasAnyRequested(IndexedVerse verse, List<String> requestedVersions) {
        for (String version : requestedVersions) {
            if (verse.translations().containsKey(version)) {
                return true;
            }
        }
        return false;
    }

    static List<String> parseRequestedVersions(Map<String, Object> event) {
        String rawParam = extractVersionsParam(event);
        if (rawParam == null || rawParam.isBlank()) {
            return ALL_VERSIONS;
        }
        Set<String> matched = new LinkedHashSet<>();
        for (String token : rawParam.split(",")) {
            String canonical = CANONICAL_VERSIONS.get(token.trim().toLowerCase(Locale.ROOT));
            if (canonical != null) {
                matched.add(canonical);
            }
        }
        return matched.isEmpty() ? ALL_VERSIONS : List.copyOf(matched);
    }

    private static String extractVersionsParam(Map<String, Object> event) {
        if (event == null || event.isEmpty()) {
            return null;
        }
        Object qsp = event.get("queryStringParameters");
        if (qsp instanceof Map<?, ?> params) {
            Object value = params.get("versions");
            if (value == null) {
                value = params.get("version");
            }
            if (value != null) {
                return value.toString();
            }
        }
        Object rawQuery = event.get("rawQueryString");
        if (rawQuery instanceof String query && !query.isBlank()) {
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                if ("versions".equals(key) || "version".equals(key)) {
                    return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }

    private static XMLInputFactory createXmlInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory;
    }

    private static Map<String, Map<String, Map<String, String>>> indexTranslation(
            XMLInputFactory factory, InputStream is) throws Exception {
        Map<String, Map<String, Map<String, String>>> index = new HashMap<>();
        streamVerses(
                factory,
                is,
                (bookNum, chapterNum, verseNum, text) -> index.computeIfAbsent(bookNum, ignored -> new HashMap<>())
                        .computeIfAbsent(chapterNum, ignored -> new HashMap<>())
                        .put(verseNum, text));
        return index;
    }

    private static List<IndexedVerse> indexPrimary(
            XMLInputFactory factory,
            InputStream is,
            Map<String, Map<String, Map<String, Map<String, String>>>> secondaryIndexes)
            throws Exception {
        List<IndexedVerse> result = new ArrayList<>();
        streamVerses(factory, is, (bookNum, chapterNum, verseNum, primaryText) -> {
            String bookName = bookName(bookNum);
            Map<String, String> texts = new LinkedHashMap<>();
            texts.put(PRIMARY_SOURCE.key(), primaryText);
            for (Map.Entry<String, Map<String, Map<String, Map<String, String>>>> entry : secondaryIndexes.entrySet()) {
                Map<String, Map<String, String>> chapters = entry.getValue().get(bookNum);
                Map<String, String> verseMap = chapters != null ? chapters.get(chapterNum) : null;
                String secondaryText = verseMap != null ? verseMap.get(verseNum) : null;
                if (secondaryText != null) {
                    texts.put(entry.getKey(), secondaryText);
                }
            }
            result.add(new IndexedVerse(bookName, chapterNum, verseNum, Collections.unmodifiableMap(texts)));
        });
        if (result.isEmpty()) {
            throw new IllegalStateException("Bible XML contained no verses");
        }
        return List.copyOf(result);
    }

    private static void streamVerses(XMLInputFactory factory, InputStream is, VerseConsumer consumer) throws Exception {
        try (is) {
            XMLStreamReader reader = factory.createXMLStreamReader(is);
            try {
                String currentBook = null;
                String currentChapter = null;
                while (reader.hasNext()) {
                    if (reader.next() != XMLStreamConstants.START_ELEMENT) {
                        continue;
                    }
                    switch (reader.getLocalName()) {
                        case "book" -> currentBook = reader.getAttributeValue(null, "number");
                        case "chapter" -> currentChapter = reader.getAttributeValue(null, "number");
                        case "verse" -> {
                            String verseNum = reader.getAttributeValue(null, "number");
                            String text = readElementText(reader);
                            consumer.accept(currentBook, currentChapter, verseNum, text);
                        }
                        default -> {}
                    }
                }
            } finally {
                reader.close();
            }
        }
    }

    private static String readElementText(XMLStreamReader reader) throws XMLStreamException {
        StringBuilder text = new StringBuilder();
        int depth = 1;
        while (depth > 0 && reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                text.append(reader.getText());
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
        return text.toString();
    }

    private static String bookName(String bookNum) {
        int bookIndex;
        try {
            bookIndex = Integer.parseInt(bookNum) - 1;
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Invalid Bible book number: " + bookNum, e);
        }
        if (bookIndex < 0 || bookIndex >= BOOK_NAMES.size()) {
            throw new IllegalStateException("Unknown Bible book number: " + bookNum);
        }
        return BOOK_NAMES.get(bookIndex);
    }

    @FunctionalInterface
    private interface VerseConsumer {
        void accept(String bookNum, String chapterNum, String verseNum, String text);
    }

    private record TranslationSource(String key, String resourcePath) {}

    record IndexedVerse(String book, String chapter, String number, Map<String, String> translations) {}
}
