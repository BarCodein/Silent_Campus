package org.quietcampus.app;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A launcher's working directory can belong to a completely unrelated application. */
final class DwsLocation {
    private DwsLocation() {}

    static Path executable() {
        String configured = System.getenv("QUIETCAMPUS_DWS");
        String local = System.getenv("LOCALAPPDATA");
        try {
            var code = DwsLocation.class.getProtectionDomain().getCodeSource();
            var classes = code == null ? null : Path.of(code.getLocation().toURI());
            return resolve(configured, local == null ? null : Path.of(local), classes);
        } catch (URISyntaxException missing) {
            throw new IllegalStateException("Cannot locate DWS");
        }
    }

    static Path resolve(String configured, Path local, Path classes) {
        if (configured != null && !configured.isBlank()) {
            Path file = Path.of(configured);
            if (!file.isAbsolute() || file.getFileName() == null
                    || !"dws.exe".equalsIgnoreCase(file.getFileName().toString())) {
                throw new IllegalArgumentException("Expected an absolute DWS executable path");
            }
            return file.normalize();
        }
        // Only recognize Maven's exploded development classes in this repository.
        if (classes != null && classes.isAbsolute() && classes.endsWith("classes")
                && classes.getNameCount() >= 4 && classes.getParent().getFileName().toString().startsWith("target")
                && classes.getParent().getParent().endsWith("app")) {
            Path repo = classes.getParent().getParent().getParent();
            Path tool = repo.resolve(".local/dws-p0/dws.exe");
            if (Files.isRegularFile(repo.resolve("tools/dev.ps1")) && Files.isRegularFile(tool)) return tool;
        }
        if (local == null || !local.isAbsolute()) throw new IllegalStateException("Missing local app directory");
        return local.resolve("QuietCampus/Tools/dws.exe");
    }
}
