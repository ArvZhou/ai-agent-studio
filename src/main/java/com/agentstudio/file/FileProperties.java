package com.agentstudio.file;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

@ConfigurationProperties(prefix = "ai.files")
public class FileProperties {

    private Path dir = Path.of("./data/uploads");

    /** Max characters extracted from one document and persisted for previews. */
    private int maxParseChars = 200_000;

    /** Max characters of one attachment injected into the chat prompt. */
    private int maxInlineCharsPerFile = 8_000;

    /** Max characters of all attachments injected into one chat prompt. */
    private int maxInlineCharsTotal = 30_000;

    private int maxPdfPages = 200;

    private int maxSpreadsheetRows = 5_000;

    public Path getDir() {
        return dir;
    }

    public void setDir(Path dir) {
        this.dir = dir;
    }

    public int getMaxParseChars() {
        return maxParseChars;
    }

    public void setMaxParseChars(int maxParseChars) {
        this.maxParseChars = maxParseChars;
    }

    public int getMaxInlineCharsPerFile() {
        return maxInlineCharsPerFile;
    }

    public void setMaxInlineCharsPerFile(int maxInlineCharsPerFile) {
        this.maxInlineCharsPerFile = maxInlineCharsPerFile;
    }

    public int getMaxInlineCharsTotal() {
        return maxInlineCharsTotal;
    }

    public void setMaxInlineCharsTotal(int maxInlineCharsTotal) {
        this.maxInlineCharsTotal = maxInlineCharsTotal;
    }

    public int getMaxPdfPages() {
        return maxPdfPages;
    }

    public void setMaxPdfPages(int maxPdfPages) {
        this.maxPdfPages = maxPdfPages;
    }

    public int getMaxSpreadsheetRows() {
        return maxSpreadsheetRows;
    }

    public void setMaxSpreadsheetRows(int maxSpreadsheetRows) {
        this.maxSpreadsheetRows = maxSpreadsheetRows;
    }
}
