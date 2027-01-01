package org.quietcampus.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HandwritingExportRequestTest {
    @Test void normalizesLineEndingsAndKeepsOnlyHeadingAndBody() {
        assertEquals("# 标题\n\n正文\n", HandwritingExportRequest.markdownFor(" 标题 ", "正文\r\n"));
        assertThrows(IllegalArgumentException.class, () -> HandwritingExportRequest.markdownFor("标题", "![图](a.png)"));
        assertThrows(IllegalArgumentException.class, () -> HandwritingExportRequest.markdownFor("A", "正文"));
    }
}
