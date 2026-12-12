package com.agentstudio.file.parser;

/**
 * Result of parsing a document.
 *
 * @param text   extracted plain text (never null, may be empty)
 * @param summary short human readable summary shown in the UI
 * @param width  image width, when applicable
 * @param height image height, when applicable
 */
public record ParseResult(String text, String summary, Integer width, Integer height) {

    public static ParseResult text(String text, String summary) {
        return new ParseResult(text, summary, null, null);
    }

    public static ParseResult empty(String summary) {
        return new ParseResult("", summary, null, null);
    }
}
