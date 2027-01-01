package org.quietcampus.app;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Validates the renderer's unopened output directory before anything may be published. */
final class HandwritingExportArtifacts {
    private HandwritingExportArtifacts() {}

    static HandwritingRenderer.Export verify(Path out, String digest, HandwritingRenderer.Style style, long seed)
            throws IOException {
        if (!Files.isDirectory(out, NOFOLLOW_LINKS) || !out.toRealPath().getParent().equals(out.getParent().toRealPath()))
            throw new IOException("Missing or external renderer directory");
        Path manifest = file(out, "manifest.json");
        if (Files.size(manifest) > 1024 * 1024) throw new IOException("Oversized manifest");
        try {
            var data = JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();
            var names = data.getAsJsonArray("pages");
            if (!digest.equalsIgnoreCase(data.get("inputSha256").getAsString())
                    || !style.name().equals(data.get("style").getAsString())
                    || !Long.toString(seed).equals(data.get("seed").getAsString()) || names.isEmpty())
                throw new IOException("Mismatched rendering job");
            var pages = new ArrayList<Path>();
            for (var name : names) {
                String expected = "page-" + (pages.size() + 1) + ".png";
                if (!expected.equals(name.getAsString())) throw new IOException("Unexpected page sequence");
                var page = file(out, expected);
                try (var in = new java.io.DataInputStream(Files.newInputStream(page, NOFOLLOW_LINKS))) {
                    if (in.readLong() != 0x89504e470d0a1a0aL || in.readInt() != 13 || in.readInt() != 0x49484452
                            || in.readInt() != 1536 || in.readInt() != 2048) throw new IOException("Invalid PNG page");
                }
                pages.add(page);
            }
            Path pdf = file(out, "document.pdf");
            try (var in = new java.io.DataInputStream(Files.newInputStream(pdf, NOFOLLOW_LINKS))) {
                if (in.readInt() != 0x25504446 || in.readByte() != '-') throw new IOException("Invalid PDF");
            }
            return new HandwritingRenderer.Export(pages, pdf, manifest);
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid renderer manifest");
        }
    }

    private static Path file(Path dir, String name) throws IOException {
        Path path = dir.resolve(name);
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) == 0
                || !path.toRealPath().getParent().equals(dir.toRealPath()))
            throw new IOException("Missing or external renderer artifact");
        return path;
    }
}
