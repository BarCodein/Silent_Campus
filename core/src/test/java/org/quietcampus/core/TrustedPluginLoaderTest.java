package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.TrustedPluginLoader.Reason.*;

public class TrustedPluginLoaderTest {
    @TempDir Path root;

    public static class Input implements PullInput {
        public String id() { return "test.extension"; }
        public int apiMajor() { return API_MAJOR; }
        public Origin origin() { return Origin.DEMO; }
        public Page pull(SourceKey source, Optional<String> cursor) {
            return new Page(List.of(), Optional.empty(), false);
        }
    }

    public static final class Old extends Input {
        public int apiMajor() { return 0; }
    }

    public static final class Broken extends Input {
        public Broken() { throw new IllegalStateException("private-failure"); }
    }

    public static final class Unavailable extends Input {
        public String id() { throw new NoClassDefFoundError("private-failure"); }
    }

    public static final class BadClose extends Input implements AutoCloseable {
        public String id() { return "bad.close"; }
        public void close() { throw new IllegalStateException("private-failure"); }
    }

    @Test
    void onlyExplicitJarIsLoadedAndEveryProviderRequiresEnable() throws Exception {
        var file = jar("trusted", Input.class.getName(), false);
        jar("unlisted", BadClose.class.getName(), false);
        PluginCatalog catalog;
        var loader = TrustedPluginLoader.open(List.of(file));
        try (loader) {
            assertTrue(loader.problems().isEmpty());
            catalog = loader.catalog();
            assertEquals(Set.of("test.extension"), catalog.ids());
            var sync = new SyncService(catalog, new SyncFixture.Memory(), RuleFixture.CLOCK, CampusPlugin.Origin.DEMO);
            var source = new SourceKey("test.extension", "alias", "test");
            assertThrows(IllegalStateException.class, () -> sync.pullOnce(source));
            catalog.enable("test.extension");
            assertEquals(SourceState.Status.CURRENT, sync.pullOnce(source).status());
        }
        assertFalse(catalog.capabilities().get("test.extension").enabled());
        assertThrows(IllegalStateException.class, () -> catalog.enable("test.extension"));
        assertThrows(IllegalStateException.class, loader::catalog);
        assertDoesNotThrow(loader::close);
        Files.move(file, root.resolve("released.jar"));
    }

    @Test
    void incompatibleFailingAndMissingProvidersAreIsolatedWithoutExposingDiagnosticText() throws Exception {
        var file = jar("fixture", String.join("\n", Broken.class.getName(), Old.class.getName(),
                "org.quietcampus.missing.Provider", Unavailable.class.getName(), Input.class.getName()), false);
        try (var loader = TrustedPluginLoader.open(List.of(file))) {
            assertEquals(Set.of("test.extension"), loader.catalog().ids());
            assertEquals(List.of(PROVIDER_FAILED, INCOMPATIBLE, PROVIDER_FAILED, PROVIDER_FAILED),
                    loader.problems().stream().map(TrustedPluginLoader.Problem::reason).toList());
            assertFalse(loader.problems().toString().contains("private-failure"));
            assertThrows(UnsupportedOperationException.class, () -> loader.problems().clear());
        }
    }

    @Test
    void duplicateJarAndDuplicatePluginAreRejectedEvenAcrossMultipleLoaders() throws Exception {
        var first = jar("first", Input.class.getName(), false);
        var second = jar("second", Input.class.getName(), false);
        try (var loader = TrustedPluginLoader.open(List.of(first, root.resolve(".").resolve("first.jar"), second))) {
            assertEquals(Set.of("test.extension"), loader.catalog().ids());
            assertEquals(List.of(new TrustedPluginLoader.Problem(1, DUPLICATE_JAR),
                    new TrustedPluginLoader.Problem(2, DUPLICATE_ID)), loader.problems());
            Files.move(second, root.resolve("discarded.jar"));
        }
    }

    @Test
    void brokenArchivesBadPathsAndIndirectDependenciesCannotHideAnotherGoodJar() throws Exception {
        var garbage = Files.writeString(root.resolve("broken.jar"), "invalid");
        var indirect = jar("references", Input.class.getName(), true);
        var empty = jar("empty", null, false);
        var malformed = jar("badmetadata", "invalid name", false);
        var last = jar("good", Input.class.getName(), false);
        try (var loader = TrustedPluginLoader.open(List.of(root, root.resolve("missing.jar"), garbage,
                indirect, empty, malformed, last))) {
            assertEquals(List.of(INVALID_PATH, UNREADABLE_JAR, UNREADABLE_JAR, INDIRECT_DEPENDENCY, NO_PROVIDER,
                    PROVIDER_FAILED), loader.problems().stream().map(TrustedPluginLoader.Problem::reason).toList());
            assertEquals(Set.of("test.extension"), loader.catalog().ids());
        }
    }

    @Test
    void cleanupFailureDoesNotKeepJarOpenOrExposeThirdPartyMessages() throws Exception {
        var file = jar("badclose", BadClose.class.getName(), false);
        var loader = TrustedPluginLoader.open(List.of(file));
        assertTrue(loader.problems().isEmpty());
        var failure = assertThrows(IllegalStateException.class, loader::close);
        assertEquals("Extension cleanup failed", failure.getMessage());
        assertNull(failure.getCause());
        Files.move(file, root.resolve("released.jar"));
        assertDoesNotThrow(loader::close);
    }

    private Path jar(String file, String descriptor, boolean indirect) throws IOException {
        var path = root.resolve(file + ".jar");
        var manifest = new Manifest();
        var attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (indirect) attributes.put(Attributes.Name.CLASS_PATH, "not-authorized.jar");
        try (var stream = new JarOutputStream(Files.newOutputStream(path), manifest)) {
            if (descriptor != null) {
                stream.putNextEntry(new JarEntry("META-INF/services/" + CampusPlugin.class.getName()));
                stream.write(descriptor.getBytes(StandardCharsets.UTF_8));
                stream.closeEntry();
            }
            for (Class<?> type : List.of(Input.class, Old.class, Broken.class, Unavailable.class, BadClose.class)) {
                String name = type.getName().replace('.', '/') + ".class";
                stream.putNextEntry(new JarEntry(name));
                try (var bytes = type.getClassLoader().getResourceAsStream(name)) {
                    assertNotNull(bytes);
                    bytes.transferTo(stream);
                }
                stream.closeEntry();
            }
        }
        return path;
    }
}
