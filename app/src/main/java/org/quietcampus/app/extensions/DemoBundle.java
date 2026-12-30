package org.quietcampus.app.extensions;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.TrustedPluginLoader;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarFile;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;

/** 只接受显式选择的课程样例。描述符和摘要用于防误选、绑定进度，不能隔离恶意代码。 */
final class DemoBundle implements AutoCloseable {
    static final String INPUT = "sample.inbox";
    static final String OUTPUT = "sample.archive";
    static final String BOTH = "sample.both";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final String HASH = "extension.demo.sha256";
    private static final Map<String, PluginCatalog.Capabilities> EXPECTED = Map.of(
            INPUT, new PluginCatalog.Capabilities(DEMO, true, false, false, false),
            OUTPUT, new PluginCatalog.Capabilities(DEMO, false, false, true, false),
            BOTH, new PluginCatalog.Capabilities(DEMO, true, false, true, false));
    private static final List<String> SERVICES = List.of("org.quietcampus.example.ArchiveOutput",
            "org.quietcampus.example.CourseExtension", "org.quietcampus.example.CourseInput");

    private Path copy;
    private TrustedPluginLoader loader;
    private PrivateWorkspace db;

    static Path local(Path path) {
        if (path.getFileSystem() != FileSystems.getDefault()) throw invalid();
        var absolute = path.toAbsolutePath().normalize();
        if (absolute.toString().startsWith("\\\\") || absolute.toString().startsWith("//") || absolute.getFileName() == null) throw invalid();
        return absolute;
    }

    static byte[] read(Path file) {
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")
                || !Files.isRegularFile(file, NOFOLLOW_LINKS)) throw invalid();
        try (var stream = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            var bytes = stream.readNBytes(MAX_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid();
            return bytes;
        } catch (IOException failure) {
            throw invalid();
        }
    }

    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private static void checkServices(Path copy) throws IOException {
        try (var jar = new JarFile(copy.toFile())) {
            var descriptor = jar.getJarEntry("META-INF/services/" + CampusPlugin.class.getName());
            if (descriptor == null || descriptor.getSize() > 4096) throw invalid();
            try (var stream = jar.getInputStream(descriptor)) {
                byte[] bytes = stream.readNBytes(4097);
                var services = new String(bytes, UTF_8).lines().map(String::strip)
                        .filter(line -> !line.isEmpty()).sorted().toList();
                if (bytes.length > 4096 || !services.equals(SERVICES)) throw invalid();
            }
        }
    }

    DemoBundle(byte[] reviewed, Path directory, SecretKey key) {
        boolean ready = false;
        try {
            Path root = local(directory).resolve("extension-demo-v1");
            Path file = root.resolve("progress.qc");
            String hash = digest(reviewed);
            boolean fresh = Files.notExists(root, NOFOLLOW_LINKS);
            if (!fresh) {
                if (!Files.isDirectory(root, NOFOLLOW_LINKS) || !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                    throw new IllegalStateException("Incomplete extension workspace");
                }
                db = PrivateWorkspace.openExisting(file, key);
                if (db.metadata(HASH).filter(hash::equals).isEmpty()) {
                    throw new SecurityException("Extension workspace mismatch");
                }
            }
            // 加载副本，原路径在审核后被替换也不会改变延迟加载的类。
            copy = Files.createTempFile("quietcampus-example-", ".jar");
            Files.write(copy, reviewed);
            checkServices(copy);
            loader = TrustedPluginLoader.open(List.of(copy));
            if (!loader.problems().isEmpty() || !loader.catalog().capabilities().equals(EXPECTED)) throw invalid();
            loader.catalog().ids().forEach(loader.catalog()::enable);
            if (fresh) {
                Files.createDirectories(root.getParent());
                Files.createDirectory(root);
                db = new PrivateWorkspace(file, key);
                db.putMetadata(HASH, hash);
            }
            ready = true;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot open extension demo");
        } finally {
            if (!ready) close();
        }
    }

    PluginCatalog catalog() {
        return loader.catalog();
    }

    PrivateWorkspace workspace() {
        return db;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Expected the reviewed local sample JAR");
    }

    @Override public void close() {
        try {
            if (loader != null) loader.close();
        } finally {
            try {
                if (db != null) db.close();
            } finally {
                try {
                    if (copy != null) Files.deleteIfExists(copy);
                } catch (IOException failure) {
                    throw new IllegalStateException("Cannot remove temporary sample JAR");
                }
            }
        }
    }
}
