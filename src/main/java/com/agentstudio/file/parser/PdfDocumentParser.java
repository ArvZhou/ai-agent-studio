package com.agentstudio.file.parser;

import java.nio.file.Path;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

@Component
public class PdfDocumentParser implements DocumentParser {

    @Override
    public boolean supports(FileKind kind) {
        return kind == FileKind.PDF;
    }

    @Override
    public ParseResult parse(Path path, FileProperties properties) throws Exception {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            int pages = document.getNumberOfPages();
            int endPage = Math.min(pages, properties.getMaxPdfPages());

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setStartPage(1);
            stripper.setEndPage(endPage);
            String text = stripper.getText(document).trim();

            if (text.isEmpty()) {
                return ParseResult.empty("PDF · %,d 页 · 未提取到文本（可能是扫描件，需要 OCR）".formatted(pages));
            }
            String summary = "PDF · %,d 页 · %,d 字符".formatted(pages, text.length());
            if (endPage < pages) {
                summary += "（仅解析前 %d 页）".formatted(endPage);
            }
            if (text.length() > properties.getMaxParseChars()) {
                text = text.substring(0, properties.getMaxParseChars());
                summary += "（已截断）";
            }
            return ParseResult.text(text, summary);
        }
    }
}
