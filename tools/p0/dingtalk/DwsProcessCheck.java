import java.io.*;
import java.nio.file.Path;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;

/** Run from repository root. Never starts an actual subscription. */
public class DwsProcessCheck {
    private static final String FIRST = "{\"text\":\"课程📚\"}";
    private static final String SECOND = "{\"text\":\"周五\\n交作业\"}";
    private static final int NOISE = 256 * 1024;

    private static void fixture() throws Exception {
        byte[] first = FIRST.getBytes(UTF_8);
        int cut = FIRST.indexOf('课') + 1;
        System.out.write(first, 0, cut);
        System.out.flush();
        System.err.write(new byte[NOISE]);
        System.err.flush();
        System.out.write(first, cut, first.length - cut);
        System.out.write(("\r\n" + SECOND + "\n{\"text\":").getBytes(UTF_8));
        System.out.flush();
        Thread.sleep(60_000);
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    private static void stop(Process process) throws InterruptedException {
        if (process.isAlive()) process.destroyForcibly();
        if (!process.waitFor(5, SECONDS)) throw new AssertionError("process still running");
    }

    private static void help(Path exe) throws Exception {
        var command = new ProcessBuilder(exe.toAbsolutePath().toString(), "event", "+listen-im", "--help");
        command.environment().put("DWS_NO_UPDATE_CHECK", "1");
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Process p = command.start();
            try {
                p.getOutputStream().close();
                var out = pool.submit(() -> p.getInputStream().readAllBytes());
                var err = pool.submit(() -> p.getErrorStream().readAllBytes());
                check(p.waitFor(20, SECONDS) && p.exitValue() == 0, "offline help exit");
                String text = new String(out.get(5, SECONDS), UTF_8) + "\n"
                        + new String(err.get(5, SECONDS), UTF_8);
                check(text.contains("all-direct") && text.contains("all-group")
                        && text.contains("ndjson"), "help options");
            } finally {
                stop(p);
            }
        }
    }

    // A line is eligible for parsing only after LF, even if a partial frame reaches EOF.
    private static int pump(InputStream source, BlockingQueue<String> events) throws IOException {
        int count = 0;
        try (var reader = new BufferedReader(new InputStreamReader(source, UTF_8.newDecoder()))) {
            var line = new StringBuilder();
            for (int c; (c = reader.read()) != -1;) {
                if (c == '\n') {
                    if (!line.isEmpty() && line.charAt(line.length() - 1) == '\r')
                        line.setLength(line.length() - 1);
                    events.add(line.toString());
                    count++;
                    line.setLength(0);
                } else {
                    if (line.length() >= 65536) throw new IOException("oversized fixture frame");
                    line.append((char)c);
                }
            }
        }
        return count;
    }

    private static void synthetic() throws Exception {
        var queue = new LinkedBlockingQueue<String>();
        var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Process p = new ProcessBuilder(java.toString(), "tools/p0/dingtalk/DwsProcessCheck.java",
                    "--fixture").start();
            try {
                p.getOutputStream().close();
                var lines = pool.submit(() -> pump(p.getInputStream(), queue));
                var diagnostics = pool.submit(() -> p.getErrorStream().transferTo(OutputStream.nullOutputStream()));
                check(FIRST.equals(queue.poll(20, SECONDS)), "split UTF-8 and CRLF");
                check(SECOND.equals(queue.poll(5, SECONDS)), "escaped newline and LF");
                check(!p.waitFor(1, SECONDS), "delivery before timeout");
                stop(p);
                check(!p.isAlive(), "child reaped");
                check(lines.get(5, SECONDS) == 2 && queue.isEmpty(), "partial final frame dropped");
                check(diagnostics.get(5, SECONDS) == NOISE, "stderr drained separately");
            } finally {
                stop(p);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--fixture")) {
            fixture();
            return;
        }
        if (args.length != 0) throw new IllegalArgumentException("Run without arguments");
        synthetic();
        help(Path.of(".local/dws-p0/dws.exe"));
    }
}
