package com.agentstudio.file.parser;

import java.nio.file.Path;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

@Component
public class SpreadsheetDocumentParser implements DocumentParser {

    @Override
    public boolean supports(FileKind kind) {
        return kind == FileKind.XLSX;
    }

    @Override
    public ParseResult parse(Path path, FileProperties properties) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (Workbook workbook = WorkbookFactory.create(path.toFile())) {
            DataFormatter formatter = new DataFormatter();
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            int sheetCount = workbook.getNumberOfSheets();
            int rowsWritten = 0;

            for (int sheetIndex = 0; sheetIndex < sheetCount; sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                sb.append("## Sheet: ").append(sheet.getSheetName()).append('\n');
                for (Row row : sheet) {
                    if (rowsWritten >= properties.getMaxSpreadsheetRows()
                            || sb.length() >= properties.getMaxParseChars()) {
                        sb.append("...[表格截断]\n");
                        break;
                    }
                    StringBuilder line = new StringBuilder();
                    int lastCell = row.getLastCellNum();
                    for (int cellIndex = 0; cellIndex < lastCell; cellIndex++) {
                        Cell cell = row.getCell(cellIndex);
                        String value = cell == null ? "" : formatter.formatCellValue(cell, evaluator);
                        if (cellIndex > 0) {
                            line.append('\t');
                        }
                        line.append(value);
                    }
                    if (!line.toString().isBlank()) {
                        sb.append(line).append('\n');
                        rowsWritten++;
                    }
                }
                sb.append('\n');
            }
            String text = sb.toString().trim();
            if (text.isEmpty()) {
                return ParseResult.empty("表格 · 未提取到内容");
            }
            String summary = "表格 · %d 个工作表 · %d 行".formatted(sheetCount, rowsWritten);
            if (text.length() > properties.getMaxParseChars()) {
                text = text.substring(0, properties.getMaxParseChars());
                summary += "（已截断）";
            }
            return ParseResult.text(text, summary);
        }
    }
}
