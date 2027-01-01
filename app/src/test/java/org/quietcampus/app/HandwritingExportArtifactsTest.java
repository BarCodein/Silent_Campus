package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class HandwritingExportArtifactsTest {
    @TempDir Path dir;

    @Test void rejectsAnEmptyPageListAndAnInvalidPdfHeader() throws Exception {
        String json = """
                {"style":"C","seed":10,"inputSha256":"abc","pages":[%s]}
                """;
        Files.writeString(dir.resolve("document.pdf"), "%PDF-1.7");
        Files.writeString(dir.resolve("manifest.json"), json.formatted(""));
        assertThrows(IOException.class, () -> HandwritingExportArtifacts.verify(
                dir, "abc", HandwritingRenderer.Style.C, 10));

        var bitmap = new BufferedImage(1536, 2048, BufferedImage.TYPE_BYTE_GRAY);
        ImageIO.write(bitmap, "png", dir.resolve("page-1.png").toFile());
        Files.writeString(dir.resolve("manifest.json"), json.formatted("\"page-1.png\""));
        Files.writeString(dir.resolve("document.pdf"), "not a PDF");
        assertThrows(IOException.class, () -> HandwritingExportArtifacts.verify(
                dir, "abc", HandwritingRenderer.Style.C, 10));
        Files.writeString(dir.resolve("document.pdf"), "%PDF-1.7");
        assertEquals(dir.resolve("page-1.png"),
                HandwritingExportArtifacts.verify(dir, "abc", HandwritingRenderer.Style.C, 10).pages().getFirst());
    }
}
