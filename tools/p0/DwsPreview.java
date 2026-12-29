import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * P0 only. Checks DWS event plans without starting a real subscription.
 * Never print raw DWS output: even a plan can contain account identifiers.
 */
public class DwsPreview {
    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2 || (args.length == 2 && !args[1].equals("--special"))
                || !Files.isRegularFile(Path.of(args[0]))) {
            throw new IllegalArgumentException("Usage: java DwsPreview.java <path-to-dws.exe> [--special]");
        }
        var executable = Path.of(args[0]).toAbsolutePath().toString();
        boolean ok = preview(executable, "at-me", "user_im_message_receive_at");
        ok &= preview(executable, "all-direct", "user_im_message_receive_o2o_all");
        ok &= preview(executable, "all-group", "user_im_message_receive_group_all");
        if (args.length == 2) {
            for (String key : new String[]{"user_todo_task_create", "user_todo_task_update",
                    "user_todo_task_delete", "user_card_action_triggered"}) {
                ok &= check(new ProcessBuilder(executable, "event", "consume", key, "--dry-run",
                        "--duration", "15s", "--max-events", "1", "--timeout", "10"), key, key);
            }
        }
        if (!ok) System.exit(1);
    }

    private static boolean preview(String executable, String kind, String expectedKey) throws Exception {
        var builder = new ProcessBuilder(executable, "event", "+listen-im",
                "--kind", kind, "--dry-run", "--format", "json", "--timeout", "10");
        return check(builder, kind, expectedKey);
    }

    private static boolean check(ProcessBuilder builder, String kind, String expectedKey) throws Exception {
        builder.environment().put("DWS_NO_UPDATE_CHECK", "1");
        try (var readers = Executors.newVirtualThreadPerTaskExecutor()) {
            var process = builder.start();
            try {
                var stdout = readers.submit(() -> process.getInputStream().readAllBytes());
                var stderr = readers.submit(() -> process.getErrorStream().readAllBytes());
                process.getOutputStream().close();
                if (!process.waitFor(20, TimeUnit.SECONDS)) {
                    throw new IOException("DWS preview timed out");
                }
                var out = new String(stdout.get(), StandardCharsets.UTF_8);
                var err = new String(stderr.get(), StandardCharsets.UTF_8);
                boolean found = out.contains(expectedKey) || err.contains(expectedKey);
                System.out.printf("%s exit=%d stdout=%d stderr=%d expectedKeyFound=%b%n",
                        kind, process.exitValue(), out.length(), err.length(), found);
                return process.exitValue() == 0 && found;
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        }
    }
}
