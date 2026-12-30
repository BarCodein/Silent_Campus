package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PersonalVaultTest {
    @TempDir Path dir;

    private static final String SAMPLE = "org-demo\nuser-alias\ngroup-1\nGROUP\ncid-sample\ncid-sample\n"
            + "direct-1\nDIRECT\npeer-sample\ndm-thread\n";

    private Map<SourceKey, DwsBinding> parse(String text) throws IOException {
        return PersonalSetup.readBindings(new BufferedReader(new StringReader(text)));
    }

    @Test
    void onlyAcceptsCompleteUnambiguousScopes() throws IOException {
        assertEquals(2, parse(SAMPLE).size());
        assertThrows(IOException.class, () -> parse("org\nuser\n"));
        assertThrows(IOException.class, () -> parse(SAMPLE.replace("direct-1", "group-1")));
        assertThrows(IOException.class, () -> parse(SAMPLE.replace("dm-thread\n", "")));
        assertThrows(IllegalArgumentException.class, () -> parse(SAMPLE.replace("DIRECT", "GROUP")));
        assertThrows(IOException.class, () -> parse(SAMPLE.replace("group-1", "--profile")));
    }

    @Test
    void neverFallsBackToUnprotectedStorage() throws IOException, InterruptedException {
        var vault = new PersonalVault(dir, new PersonalVault.Protection() {
            public byte[] protect(byte[] data) throws IOException { throw new IOException(); }
            public byte[] unprotect(byte[] data) { throw new AssertionError(); }
        });
        assertTrue(vault.load().isEmpty());
        var targets = parse(SAMPLE);
        assertThrows(IOException.class, () -> vault.enroll(Instant.EPOCH, targets));
        assertTrue(vault.load().isEmpty());
        Files.write(vault.dataFile(), new byte[] {1, 2});
        assertThrows(IOException.class, vault::load);
        assertThrows(IOException.class, () -> vault.enroll(Instant.EPOCH, targets));
        assertEquals(2, Files.size(vault.dataFile()));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void currentUserProtectionSurvivesRestartAndRejectsTampering() throws Exception {
        var vault = new PersonalVault(dir, new WindowsProtection());
        var targets = parse(SAMPLE);
        var since = Instant.ofEpochMilli(123);
        vault.enroll(since, targets);
        var profile = vault.load().orElseThrow();
        assertEquals(since, profile.since());
        assertEquals(targets, profile.bindings());
        assertFalse(profile.toString().contains("cid-sample"));
        assertThrows(IOException.class, () -> vault.enroll(since, targets));
        try (var db = new PrivateWorkspace(vault.dataFile(), profile.key())) {
            db.putMetadata("roundtrip", "sample-private-state");
        }
        var second = new PersonalVault(dir, new WindowsProtection()).load().orElseThrow();
        try (var db = new PrivateWorkspace(vault.dataFile(), second.key())) {
            assertEquals("sample-private-state", db.metadata("roundtrip").orElseThrow());
        }
        Path file = dir.resolve("profile.dpapi");
        byte[] bytes = Files.readAllBytes(file);
        assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains("peer-sample"));
        assertFalse(new String(Files.readAllBytes(vault.dataFile()), StandardCharsets.ISO_8859_1)
                .contains("sample-private-state"));
        bytes[bytes.length - 2] ^= 1;
        Files.write(file, bytes);
        assertThrows(IOException.class, vault::load);
    }
}
