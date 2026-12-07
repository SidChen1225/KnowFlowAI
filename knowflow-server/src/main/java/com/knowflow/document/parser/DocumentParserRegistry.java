package com.knowflow.document.parser;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class DocumentParserRegistry {

    private final PdfDocumentParser pdfParser;
    private final DocxDocumentParser docxParser;
    private final DocDocumentParser docParser;
    private final TxtDocumentParser txtParser;
    private final KnowFlowProperties properties;

    public ParsedDocument parse(Path path, String extension) {
        String ext = extension.toLowerCase(Locale.ROOT);
        try {
            ParsedDocument parsed = switch (ext) {
                case "pdf" -> pdfParser.parse(path);
                case "docx" -> docxParser.parse(path);
                case "doc" -> docParser.parse(path);
                case "txt" -> txtParser.parse(path);
                default -> throw new BusinessException(
                        ErrorCode.UNPROCESSABLE_ENTITY,
                        "不支持的文件类型"
                );
            };
            if (parsed.pageCount() > properties.getProcessing().getMaxPages()) {
                throw new BusinessException(
                        ErrorCode.UNPROCESSABLE_ENTITY,
                        "文档页数超过限制"
                );
            }
            if (parsed.characterCount() > properties.getProcessing().getMaxChars()) {
                throw new BusinessException(
                        ErrorCode.UNPROCESSABLE_ENTITY,
                        "文档文本量超过限制"
                );
            }
            if (parsed.pages().stream().allMatch(page -> page.text() == null || page.text().isBlank())) {
                throw new BusinessException(ErrorCode.UNPROCESSABLE_ENTITY, "文档没有可解析文本");
            }
            return parsed;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.UNPROCESSABLE_ENTITY, "文档解析失败", ex);
        }
    }
}
