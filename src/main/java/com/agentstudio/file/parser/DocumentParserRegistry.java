package com.agentstudio.file.parser;

import java.nio.file.Path;
import java.util.List;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DocumentParserRegistry {

    private static final Logger log = LoggerFactory.getLogger(DocumentParserRegistry.class);

    private final List<DocumentParser> parsers;

    public DocumentParserRegistry(List<DocumentParser> parsers) {
        this.parsers = parsers;
    }

    public ParseResult parse(FileKind kind, Path path, FileProperties properties) {
        return parsers.stream()
                .filter(parser -> parser.supports(kind))
                .findFirst()
                .map(parser -> {
                    try {
                        return parser.parse(path, properties);
                    }
                    catch (Exception e) {
                        log.warn("Failed to parse {}: {}", path, e.getMessage(), e);
                        return new ParseResult("", "解析失败：" + e.getMessage(), null, null);
                    }
                })
                .orElseGet(() -> ParseResult.empty("该文件类型暂不支持内容解析"));
    }
}
