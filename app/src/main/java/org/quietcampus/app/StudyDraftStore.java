package org.quietcampus.app;

import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;
import org.quietcampus.desktop.WorkspaceStudy.Snapshot;
import org.quietcampus.storage.PrivateWorkspace;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.ConcurrentModificationException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Stored inside the workspace ciphertext. A scratch pad has no implicit task or source. */
final class StudyDraftStore {
    private static final int FORMAT = 3;
    private final PrivateWorkspace db;

    StudyDraftStore(PrivateWorkspace db) { this.db = db; }

    private String slot(Optional<UUID> task) {
        if (task.isPresent() && db.tasks().find(task.get()).isEmpty()) {
            throw new IllegalArgumentException("Task not available");
        }
        return "study.notebook." + task.map(UUID::toString).orElse("scratch");
    }

    Snapshot read(Optional<UUID> task) {
        String key = slot(task);
        return db.metadata(key).map(value -> decode(key, value)).orElseGet(Snapshot::empty);
    }

    Snapshot save(Optional<UUID> task, long version, Draft draft) {
        Objects.requireNonNull(draft);
        if (version < 0) throw new IllegalArgumentException("Invalid notebook version");
        String key = slot(task);
        for (int attempt = 0; attempt < 3; attempt++) {
            var batch = db.metadataBatch(Set.of(key));
            var saved = Optional.ofNullable(batch.values().get(key)).map(data -> decode(key, data))
                    .orElseGet(Snapshot::empty);
            if (saved.draft().filter(draft::equals).isPresent()
                    && (version == saved.version() || version == saved.version() - 1)) return saved;
            if (saved.version() != version) throw new ConcurrentModificationException();
            var next = new Snapshot(Math.incrementExact(version), Optional.of(draft));
            try {
                db.updateMetadata(batch.version(), Map.of(key, encode(key, next)), Set.of());
                return next;
            } catch (ConcurrentModificationException changed) {
                // A reminder in another namespace may have advanced metadata. Check this slot again.
                if (attempt == 2) throw changed;
            }
        }
        throw new ConcurrentModificationException();
    }

    private static String encode(String key, Snapshot snapshot) {
        var data = new ByteArrayOutputStream();
        var draft = snapshot.draft().orElseThrow();
        try (var out = new DataOutputStream(data)) {
            out.writeByte(FORMAT);
            out.writeUTF(key);
            out.writeLong(snapshot.version());
            out.writeUTF(draft.title());
            out.writeUTF(draft.body());
            out.writeUTF(draft.paper().name());
            out.writeBoolean(draft.handwriting());
            out.writeUTF(draft.questions());
            out.writeByte(draft.answers().size());
            for (String answer : draft.answers()) out.writeUTF(answer);
            out.writeUTF(draft.requirements());
            out.writeByte(draft.reviewed().size());
            for (String item : draft.reviewed()) out.writeUTF(item);
            out.writeUTF(draft.quizFingerprint().orElse(""));
        } catch (IOException unexpected) {
            throw new IllegalStateException("Cannot serialize draft");
        }
        return Base64.getEncoder().encodeToString(data.toByteArray());
    }

    private static Snapshot decode(String key, String data) {
        try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data)))) {
            int format = in.readUnsignedByte();
            if (format < 1 || format > FORMAT || !in.readUTF().equals(key)) throw new IOException();
            long version = in.readLong();
            String title = in.readUTF();
            String body = in.readUTF();
            var paper = Paper.valueOf(in.readUTF());
            int handwriting = in.readUnsignedByte();
            String questions = in.readUTF();
            int count = in.readUnsignedByte();
            if (count > 40 || handwriting > 1) throw new IOException();
            var answers = new ArrayList<String>();
            for (int i = 0; i < count; i++) answers.add(in.readUTF());
            String requirements = format == 1 ? "" : in.readUTF();
            int checked = format == 1 ? 0 : in.readUnsignedByte();
            if (checked > 16) throw new IOException();
            var reviewed = new ArrayList<String>();
            for (int i = 0; i < checked; i++) reviewed.add(in.readUTF());
            Optional<String> fingerprint = format < 3 ? Optional.empty() : Optional.of(in.readUTF()).filter(s -> !s.isEmpty());
            if (in.read() != -1) throw new IOException();
            return new Snapshot(version,
                    Optional.of(new Draft(title, body, paper, handwriting == 1, questions, answers,
                            requirements, reviewed, fingerprint)));
        } catch (IOException | IllegalArgumentException invalid) {
            throw new IllegalStateException("Cannot restore notebook");
        }
    }
}
