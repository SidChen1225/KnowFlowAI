package com.knowflow.document.parser;

import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Component
public class DocDocumentParser implements DocumentParser {

    @Override
    public ParsedDocument parse(Path path) throws Exception {
        try (InputStream input = Files.newInputStream(path);
             HWPFDocument document = new HWPFDocument(input);
             WordExtractor extractor = new WordExtractor(document)) {
            String text = extractor.getText();
            return new ParsedDocument(1, List.of(new ParsedPage(1, text == null ? "" : text)));
        }
    }
}
