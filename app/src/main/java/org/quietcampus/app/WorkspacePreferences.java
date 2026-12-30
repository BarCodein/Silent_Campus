package org.quietcampus.app;

import org.quietcampus.core.RuleSettings;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.storage.PrivateWorkspace;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** User keywords are personal data and live inside the encrypted workspace. */
final class WorkspacePreferences {
    private static final String SETTINGS = "workspace.settings";
    private static final int MAX_KEYWORDS = 200;
    private static final int MAX_WORD_LENGTH = 128;

    private WorkspacePreferences() {}

    static RuleSettings rules(WorkspaceSettings settings) {
        var defaults = RuleSettings.defaults();
        var urgent = new HashSet<>(defaults.urgentKeywords());
        urgent.addAll(settings.urgentKeywords());
        return new RuleSettings(defaults.urgentWindow(), defaults.checkInLifetime(), settings.urgentPrivate(),
                settings.urgentMention(), settings.urgentImportant(), urgent, defaults.actionKeywords(),
                Set.copyOf(settings.mutedKeywords()), defaults.delegateKeywords());
    }

    static void save(PrivateWorkspace db, WorkspaceSettings settings) {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            out.writeByte(2);
            out.writeBoolean(settings.remindersEnabled());
            out.writeBoolean(settings.hideTitles());
            out.writeBoolean(settings.closeToTray());
            out.writeInt(settings.snoozeMinutes());
            writeWords(out, settings.urgentKeywords());
            writeWords(out, settings.mutedKeywords());
            out.writeBoolean(settings.urgentPrivate());
            out.writeBoolean(settings.urgentMention());
            out.writeBoolean(settings.urgentImportant());
            out.writeBoolean(settings.collectUsage());
        } catch (IOException failed) {
            throw new IllegalStateException("Unable to encode settings");
        }
        db.putMetadata(SETTINGS, Base64.getEncoder().encodeToString(buf.toByteArray()));
    }

    static WorkspaceSettings load(PrivateWorkspace db) {
        var saved = db.metadata(SETTINGS);
        if (saved.isEmpty()) return WorkspaceSettings.defaults();
        try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(saved.get())))) {
            int version = in.readUnsignedByte();
            if (version != 1 && version != 2) throw new IOException();
            var settings = new WorkspaceSettings(in.readBoolean(), in.readBoolean(), in.readBoolean(),
                    in.readInt(), readWords(in), readWords(in), in.readBoolean(), in.readBoolean(), in.readBoolean(),
                    version >= 2 && in.readBoolean());
            if (in.read() != -1) throw new IOException();
            return settings;
        } catch (IOException | IllegalArgumentException invalid) {
            throw new IllegalStateException("Invalid settings");
        }
    }

    private static void writeWords(DataOutputStream out, List<String> words) throws IOException {
        if (words.size() > MAX_KEYWORDS) throw new IllegalArgumentException("Too many keywords");
        out.writeShort(words.size());
        for (var word : words) {
            if (word.length() > MAX_WORD_LENGTH) throw new IllegalArgumentException("Keyword too long");
            out.writeUTF(word);
        }
    }

    private static List<String> readWords(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        if (count > MAX_KEYWORDS) throw new IOException();
        var words = new ArrayList<String>();
        for (int i = 0; i < count; i++) {
            String word = in.readUTF();
            if (word.length() > MAX_WORD_LENGTH) throw new IOException();
            words.add(word);
        }
        return words;
    }
}
