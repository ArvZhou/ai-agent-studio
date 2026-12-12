package com.agentstudio.file.parser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;
import org.springframework.stereotype.Component;

@Component
public class TextDocumentParser implements DocumentParser {

    @Override
    public boolean supports(FileKind kind) {
        return kind == FileKind.TEXT;
    }

    @Override
    public ParseResult parse(Path path, FileProperties properties) throws Exception {
        byte[] bytes = Files.readAllBytes(path);
        if (containsNullByte(bytes)) {
            return ParseResult.empty("文本解析失败：文件包含二进制内容");
        }
        String text = new String(bytes, StandardCharsets.UTF_8)
                .replace("\r\n", "\n")
                .replace(String.valueOf((char) 0), "");
        if (!text.isEmpty() && text.charAt(0) == 0xFEFF) {
            text = text.substring(1);
        }
        String summary = "文本 · %,d 字符".formatted(text.length());
        if (text.length() > properties.getMaxParseChars()) {
            text = text.substring(0, properties.getMaxParseChars());
            summary += "（已截断）";
        }
        return ParseResult.text(text, summary);
    }

    private static boolean containsNullByte(byte[] bytes) {
        int limit = Math.min(bytes.length, 8192);
        for (int i = 0; i < limit; i++) {
            if (bytes[i] == 0) {
                return true;
            }
        }
        return false;
    }
}
