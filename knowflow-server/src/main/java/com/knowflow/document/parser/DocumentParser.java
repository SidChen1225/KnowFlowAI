package com.knowflow.document.parser;

import java.nio.file.Path;

public interface DocumentParser {
    ParsedDocument parse(Path path) throws Exception;
}
