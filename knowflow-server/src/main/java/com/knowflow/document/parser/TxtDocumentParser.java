package com.knowflow.document.parser;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Component
public class TxtDocumentParser implements DocumentParser {

    @Override
    public ParsedDocument parse(Path path) throws Exception {
        String text = Files.readString(path, StandardCharsets.UTF_8);
        return new ParsedDocument(1, List.of(new ParsedPage(1, text)));
    }
}
