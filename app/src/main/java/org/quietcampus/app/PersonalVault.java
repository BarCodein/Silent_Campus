package org.quietcampus.app;

import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Explicit local enrollment, separate from DWS's own login and from all demo modes. */
final class PersonalVault {
    interface Protection {
        byte[] protect(byte[] plain) throws IOException, InterruptedException;
        byte[] unprotect(byte[] sealed) throws IOException, InterruptedException;
    }

    record Profile(SecretKey key, Instant since, Map<SourceKey, DwsBinding> bindings) {
        Profile {
            Objects.requireNonNull(key);
            Objects.requireNonNull(since);
            bindings = Map.copyOf(bindings);
            if (bindings.isEmpty() || bindings.size() > 64) throw new IllegalArgumentException("Invalid enrollment");
            var first = bindings.values().iterator().next();
            for (var entry : bindings.entrySet()) {
                SourceKey alias = entry.getKey();
                DwsBinding target = entry.getValue();
                if (!DingTalkInput.ID.equals(alias.pluginId()) || !"school".equals(alias.account())
                        || !alias.scope().matches("[a-z][a-z0-9-]{0,42}")
                        || !target.organizationId().equals(first.organizationId())
                        || !target.userId().equals(first.userId())) {
                    throw new IllegalArgumentException("Inconsistent enrollment");
                }
            }
            if (bindings.values().stream().map(DwsBinding::conversationId).distinct().count() != bindings.size()) {
                throw new IllegalArgumentException("Duplicate source");
            }
        }

        @Override public String toString() {
            return "Profile[sources=" + bindings.size() + "]";
        }
    }

    private static final int FORMAT = 0x51435001;
    private static final int KEY_BYTES = 32;
    private final Path directory;
    private final Path vault;
    private final Protection protection;

    PersonalVault(Path directory, Protection protection) {
        this.directory = directory.toAbsolutePath().normalize();
        this.vault = this.directory.resolve("profile.dpapi");
        this.protection = Objects.requireNonNull(protection);
    }

    static PersonalVault currentUser() {
        String local = System.getenv("LOCALAPPDATA");
        if (local == null || !Path.of(local).isAbsolute()) throw new IllegalStateException("Missing user directory");
        return new PersonalVault(Path.of(local, "QuietCampus", "Personal"), new WindowsProtection());
    }

    Path dataFile() {
        return directory.resolve("inbox.qc");
    }

    Path preferencesFile() {
        return directory.resolve("state.db");
    }

    void enroll(Instant since, Map<SourceKey, DwsBinding> bindings) throws IOException, InterruptedException {
        enroll(since, bindings, Optional.empty());
    }

    void enroll(Instant since, Map<SourceKey, DwsBinding> bindings, Optional<String> labels)
            throws IOException, InterruptedException {
        if (Files.notExists(directory)) {
            Files.createDirectories(directory.getParent());
            // Publish the profile and sealed database together. Concurrent initializers cannot replace a winner.
            Path stage = Files.createTempDirectory(directory.getParent(), ".new-workspace-");
            var staged = new PersonalVault(stage, protection);
            staged.initialize(since, bindings, labels);
            if (Thread.interrupted()) throw new InterruptedException();
            Files.move(stage, directory);
            return;
        }
        initialize(since, bindings, labels);
    }

    private void initialize(Instant since, Map<SourceKey, DwsBinding> bindings, Optional<String> labels)
            throws IOException, InterruptedException {
        Files.createDirectories(directory);
        if (!Files.notExists(vault) || !Files.notExists(dataFile()) || !Files.notExists(preferencesFile())) {
            throw new IOException("Workspace already enrolled");
        }
        byte[] key = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(key);
        try {
            var profile = new Profile(new SecretKeySpec(key, "AES"), since, bindings);
            var buffer = new ByteArrayOutputStream();
            try (var data = new DataOutputStream(buffer)) {
                data.writeInt(FORMAT);
                data.write(key);
                data.writeLong(since.toEpochMilli());
                data.writeInt(profile.bindings().size());
                for (var entry : profile.bindings().entrySet()) {
                    data.writeUTF(entry.getKey().scope());
                    var id = entry.getValue();
                    data.writeUTF(id.organizationId());
                    data.writeUTF(id.userId());
                    data.writeUTF(id.kind().name());
                    data.writeUTF(id.targetId());
                    data.writeUTF(id.conversationId());
                }
            }
            byte[] plain = buffer.toByteArray();
            byte[] sealed;
            try {
                sealed = protection.protect(plain);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
            if (sealed.length == 0 || sealed.length > 65536) throw new IOException("Invalid protected data");
            Path pending = Files.createTempFile(directory, "enroll-", ".tmp");
            try {
                Files.write(pending, sealed);
                Files.move(pending, vault);
            } finally {
                Files.deleteIfExists(pending);
            }
            try (var db = new PrivateWorkspace(dataFile(), profile.key())) {
                db.putMetadata("workspace.created", since.toString());
                labels.ifPresent(value -> db.putMetadata("workspace.labels", value));
                db.health();
            }
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    Optional<Profile> load() throws IOException, InterruptedException {
        if (Files.notExists(vault) && Files.notExists(dataFile()) && Files.notExists(preferencesFile())) {
            return Optional.empty();
        }
        if (!Files.isRegularFile(dataFile())) throw new IOException("Existing workspace data missing");
        if (!Files.isRegularFile(vault) || Files.size(vault) > 65536) throw new IOException("Missing or invalid profile");
        byte[] plain = protection.unprotect(Files.readAllBytes(vault));
        try (var data = new DataInputStream(new ByteArrayInputStream(plain))) {
            if (data.readInt() != FORMAT) throw new IOException("Unknown profile format");
            byte[] raw = new byte[KEY_BYTES];
            SecretKey key;
            try {
                data.readFully(raw);
                key = new SecretKeySpec(raw, "AES");
            } finally {
                Arrays.fill(raw, (byte) 0);
            }
            Instant since = Instant.ofEpochMilli(data.readLong());
            int count = data.readInt();
            if (count < 1 || count > 64) throw new IOException("Invalid source count");
            var bindings = new LinkedHashMap<SourceKey, DwsBinding>();
            for (int i = 0; i < count; i++) {
                var source = new SourceKey(DingTalkInput.ID, "school", data.readUTF());
                var target = new DwsBinding(data.readUTF(), data.readUTF(),
                        DwsBinding.Kind.valueOf(data.readUTF()), data.readUTF(), data.readUTF());
                if (bindings.put(source, target) != null) throw new IOException("Duplicate source");
            }
            if (data.read() != -1) throw new IOException("Trailing profile data");
            return Optional.of(new Profile(key, since, bindings));
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Invalid profile");
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }
}
