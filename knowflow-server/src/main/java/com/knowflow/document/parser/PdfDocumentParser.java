package com.knowflow.document.parser;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
public class PdfDocumentParser implements DocumentParser {

    static {
        // Avoid writing PDFBox's font cache to the user home; the process may run
        // under a restricted service account.
        System.setProperty(
                "pdfbox.fontcache",
                Path.of(System.getProperty("java.io.tmpdir"), "pdfbox-cache").toString()
        );
    }

    @Override
    public ParsedDocument parse(Path path) throws Exception {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            int pageCount = document.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            List<ParsedPage> pages = new ArrayList<>(pageCount);
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(new ParsedPage(page, stripper.getText(document)));
            }
            return new ParsedDocument(pageCount, pages);
        }
    }
}
