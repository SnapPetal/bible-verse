package com.thonbecker.bibleverse.model;

import java.util.Map;

public record RandomBibleVerseResponse(String book, String chapter, String verse, Map<String, String> text) {}
