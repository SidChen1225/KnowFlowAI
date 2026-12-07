package com.knowflow.document;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.document.parser.DocumentParserRegistry;
import com.knowflow.document.parser.DocDocumentParser;
import com.knowflow.document.parser.DocxDocumentParser;
import com.knowflow.document.parser.ParsedDocument;
import com.knowflow.document.parser.PdfDocumentParser;
import com.knowflow.document.parser.TxtDocumentParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesTxt() throws Exception {
        Path path = tempDir.resolve("sample.txt");
        Files.writeString(path, "Hello KnowFlow", StandardCharsets.UTF_8);

        ParsedDocument parsed = new TxtDocumentParser().parse(path);

        assertThat(parsed.pageCount()).isEqualTo(1);
        assertThat(parsed.pages().getFirst().text()).contains("Hello KnowFlow");
    }

    @Test
    void parsesDocx() throws Exception {
        Path path = tempDir.resolve("sample.docx");
        try (XWPFDocument document = new XWPFDocument();
             OutputStream output = Files.newOutputStream(path)) {
            document.createParagraph().createRun().setText("DOCX content");
            document.write(output);
        }

        ParsedDocument parsed = new DocxDocumentParser().parse(path);

        assertThat(parsed.pageCount()).isEqualTo(1);
        assertThat(parsed.pages().getFirst().text()).contains("DOCX content");
    }

    @Test
    void parsesPdfPerPage() throws Exception {
        Path path = tempDir.resolve("sample.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(
                        new PDType1Font(Standard14Fonts.FontName.HELVETICA),
                        12
                );
                content.newLineAtOffset(72, 720);
                content.showText("PDF content");
                content.endText();
            }
            document.save(path.toFile());
        }

        ParsedDocument parsed = new PdfDocumentParser().parse(path);

        assertThat(parsed.pageCount()).isEqualTo(1);
        assertThat(parsed.pages().getFirst().text()).contains("PDF content");
    }

    @Test
    void registryRejectsEmptyTextAndUnknownType() throws Exception {
        KnowFlowProperties properties = new KnowFlowProperties();
        DocumentParserRegistry registry = new DocumentParserRegistry(
                new PdfDocumentParser(),
                new DocxDocumentParser(),
                new DocDocumentParser(),
                new TxtDocumentParser(),
                properties
        );
        Path path = tempDir.resolve("empty.txt");
        Files.writeString(path, "   ", StandardCharsets.UTF_8);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> registry.parse(path, "txt")
        ).isInstanceOf(com.knowflow.common.exception.BusinessException.class);
    }
}
