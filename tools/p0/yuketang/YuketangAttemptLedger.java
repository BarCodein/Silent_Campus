import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Guard against process restart between an attempt and its receipt. Call only after a fresh
 * room check and before the first interaction. No answer, account name or question text is stored.
 */
final class YuketangAttemptLedger {
    private final Path directory;

    YuketangAttemptLedger(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
    }

    /** A restart must not allow a second lesson in the same slot to claim a fresh set of questions. */
    boolean bindLesson(String accountAlias, YuketangLesson.Slot slot, String lessonKey) throws IOException {
        String slotKey = digest("slot", accountAlias, slot.course(), slot.group(),
                slot.start().toString(), slot.finish().toString());
        Path marker = directory.resolve(slotKey + ".lesson");
        String expected = digest("lesson", slotKey, lessonKey);
        try {
            Files.writeString(marker, expected, StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW);
            return true;
        } catch (FileAlreadyExistsException previous) {
            // Fail closed on a partial write, concurrent startup or a different room.
            if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) return false;
            try (var in = Files.newInputStream(marker, LinkOption.NOFOLLOW_LINKS)) {
                var existing = new String(in.readNBytes(expected.length() + 1), StandardCharsets.US_ASCII);
                return expected.equals(existing);
            }
        }
    }

    boolean claim(String accountAlias, String lessonKey, String questionKey) throws IOException {
        String key = digest(accountAlias, lessonKey, questionKey);
        try {
            Files.createFile(directory.resolve(key + ".attempt"));
            return true;
        } catch (FileAlreadyExistsException duplicate) {
            return false;
        }
    }

    private static String digest(String... parts) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                if (part == null || part.isBlank()) throw new IllegalArgumentException("Empty attempt key");
                byte[] value = part.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(value.length).array());
                digest.update(value);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
