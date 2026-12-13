package com.thonbecker.bibleverse.functions;

import com.thonbecker.bibleverse.model.RandomBibleVerseResponse;
import com.thonbecker.bibleverse.service.ConditionalOnRandomVerse;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnRandomVerse
public class RandomBibleVerseHandler implements Supplier<RandomBibleVerseResponse> {
    private static final Logger log = LoggerFactory.getLogger(RandomBibleVerseHandler.class);
    private static final String BSB_RESOURCE = "bible/bsb/bible.xml";
    private static final String GREEK_RESOURCE = "bible/greek/bible.xml";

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
            Map<String, Map<String, Map<String, String>>> greekIndex =
                    indexGreek(factory, new ClassPathResource(GREEK_RESOURCE).getInputStream());
            this.verses = indexEnglish(factory, new ClassPathResource(BSB_RESOURCE).getInputStream(), greekIndex);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load Bible XML data", e);
        }
    }

    @Override
    public RandomBibleVerseResponse get() {
        return toResponse(verses.get(ThreadLocalRandom.current().nextInt(verses.size())));
    }

    List<IndexedVerse> indexedVerses() {
        return verses;
    }

    RandomBibleVerseResponse toResponse(IndexedVerse verse) {
        Map<String, String> verseText = new LinkedHashMap<>();
        verseText.put("BSB", verse.bsb);
        if (verse.greek != null) {
            verseText.put("Greek", verse.greek);
        } else {
            log.info("No Greek data found for {} {}:{}", verse.book, verse.chapter, verse.number);
        }

        return new RandomBibleVerseResponse(
                verse.book, verse.chapter, verse.number, Collections.unmodifiableMap(verseText));
    }

    private static XMLInputFactory createXmlInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory;
    }

    private static Map<String, Map<String, Map<String, String>>> indexGreek(XMLInputFactory factory, InputStream is)
            throws Exception {
        Map<String, Map<String, Map<String, String>>> greekIndex = new HashMap<>();
        streamVerses(
                factory,
                is,
                (bookNum, chapterNum, verseNum, text) -> greekIndex
                        .computeIfAbsent(bookNum, ignored -> new HashMap<>())
                        .computeIfAbsent(chapterNum, ignored -> new HashMap<>())
                        .put(verseNum, text));
        return greekIndex;
    }

    private static List<IndexedVerse> indexEnglish(
            XMLInputFactory factory, InputStream is, Map<String, Map<String, Map<String, String>>> greekIndex)
            throws Exception {
        List<IndexedVerse> result = new ArrayList<>();
        streamVerses(factory, is, (bookNum, chapterNum, verseNum, bsbText) -> {
            String bookName = bookName(bookNum);
            Map<String, Map<String, String>> greekChapters = greekIndex.get(bookNum);
            Map<String, String> greekVerses = greekChapters != null ? greekChapters.get(chapterNum) : null;
            String greekText = greekVerses != null ? greekVerses.get(verseNum) : null;
            result.add(new IndexedVerse(bookName, chapterNum, verseNum, bsbText, greekText));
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

    record IndexedVerse(String book, String chapter, String number, String bsb, String greek) {}
}
