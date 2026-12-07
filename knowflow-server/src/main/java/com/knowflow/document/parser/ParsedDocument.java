package com.knowflow.document.parser;

import java.util.List;

public record ParsedDocument(
        int pageCount,
        List<ParsedPage> pages
) {
    public int characterCount() {
        return pages.stream().mapToInt(page -> page.text().length()).sum();
    }
}
