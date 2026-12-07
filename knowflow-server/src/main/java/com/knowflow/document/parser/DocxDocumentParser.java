package com.knowflow.document.parser;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
public class DocxDocumentParser implements DocumentParser {

    @Override
    public ParsedDocument parse(Path path) throws Exception {
        StringBuilder text = new StringBuilder();
        try (InputStream input = Files.newInputStream(path);
             XWPFDocument document = new XWPFDocument(input)) {
            for (XWPFParagraph paragraph : document.getParagraphs()) {
                append(text, paragraph.getText());
            }
            for (XWPFTable table : document.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        append(text, cell.getText());
                    }
                }
            }
        }
        List<ParsedPage> pages = new ArrayList<>();
        pages.add(new ParsedPage(1, text.toString()));
        return new ParsedDocument(1, pages);
    }

    private void append(StringBuilder target, String value) {
        if (value != null && !value.isBlank()) {
            target.append(value).append('\n');
        }
    }
}
