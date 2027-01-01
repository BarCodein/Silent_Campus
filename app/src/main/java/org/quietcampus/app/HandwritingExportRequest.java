package org.quietcampus.app;

/** Pure request normalization for handwriting export; no file, process or environment access. */
final class HandwritingExportRequest {
    private HandwritingExportRequest() {}

    /** Builds the only document text sent to the renderer: a Han title followed by the body. */
    static String markdownFor(String title, String body) {
        if (title == null || title.isBlank()) throw new IllegalArgumentException("Missing handwriting title");
        if (body == null || body.isBlank()) throw new IllegalArgumentException("Missing handwriting body");
        String heading = title.strip();
        if (!heading.codePoints().allMatch(HandwritingExportRequest::isHan)) {
            throw new IllegalArgumentException("Handwriting title must contain Han characters only");
        }
        String text = body.replace("\r\n", "\n").replace('\r', '\n');
        if (text.lines().anyMatch(line -> line.strip().startsWith("!["))) {
            throw new IllegalArgumentException("Images are not supported in this handwriting export");
        }
        return "# " + heading + "\n\n" + text + (text.endsWith("\n") ? "" : "\n");
    }

    private static boolean isHan(int code) {
        return (code >= 0x3400 && code <= 0x9FFF)
                || (code >= 0x20000 && code <= 0x2A6DF)
                || (code >= 0x2A700 && code <= 0x2EBEF);
    }
}
