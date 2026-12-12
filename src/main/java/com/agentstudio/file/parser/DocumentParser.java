package com.agentstudio.file.parser;

import java.nio.file.Path;

import com.agentstudio.file.FileKind;
import com.agentstudio.file.FileProperties;

public interface DocumentParser {

    boolean supports(FileKind kind);

    ParseResult parse(Path path, FileProperties properties) throws Exception;
}
