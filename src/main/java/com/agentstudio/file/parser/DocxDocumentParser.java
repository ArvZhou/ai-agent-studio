package com.agentstudio.file.parser;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

@Component
public class DocxDocumentParser implements DocumentParser {

    @Override
    public boolean supports(FileKind kind) {
        return kind == FileKind.DOCX;
    }

    @Override
    public ParseResult parse(Path path, FileProperties properties) throws Exception {
        StringBuilder sb = new StringBuilder();
        int paragraphs = 0;

        try (InputStream in = Files.newInputStream(path); XWPFDocument document = new XWPFDocument(in)) {
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String text = paragraph.getText();
                    if (text != null && !text.isBlank()) {
                        sb.append(text).append('\n');
                        paragraphs++;
                    }
                }
                else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        StringBuilder rowText = new StringBuilder();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            if (!rowText.isEmpty()) {
                                rowText.append(" | ");
                            }
                            rowText.append(cell.getText().replace("\n", " ").trim());
                        }
                        if (!rowText.isEmpty()) {
                            sb.append(rowText).append('\n');
                        }
                    }
                }
                if (sb.length() > properties.getMaxParseChars() * 2L) {
                    break;
                }
            }
        }

        String text = sb.toString().trim();
        if (text.isEmpty()) {
            return ParseResult.empty("Word 文档 · 未提取到文本");
        }
        String summary = "Word · %d 段 · %,d 字符".formatted(paragraphs, text.length());
        if (text.length() > properties.getMaxParseChars()) {
            text = text.substring(0, properties.getMaxParseChars());
            summary += "（已截断）";
        }
        return ParseResult.text(text, summary);
    }
}
