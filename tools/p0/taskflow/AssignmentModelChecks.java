import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.quietcampus.core.AssignmentExchange;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** No adapter, credential, destination, HTML or file input. Only the built-in fictional car exercise. */
final class AssignmentModelChecks {
    // Keep the browser fixture independent of the core sample. Even a single changed space must stop the replay.
    private static final String PAGE = AssignmentPageChecks.ModelForm.START + """
            <main><article>
            <h1>小车做直线运动</h1>
            <p>小车从静止出发，以恒定加速度 a = 2 m/s² 行驶 4 s，随后保持此时速度继续同向行驶 6 s。</p>
            <p>求加速结束时的速度、两段位移、全程总位移与平均速度。列出公式和代入过程，结果保留两位小数并写明单位。</p>
            </article></main>
            """ + AssignmentPageChecks.ModelForm.END;
    private static final UUID ID = UUID.fromString("abe058ca-9a05-45f1-a7e9-a0eb6b28b001");
    private static final String REPLY = """
            {"version":1,"requestId":"%s","title":"小车做直线运动",
             "body":"## 加速段\\nv = at = 2 × 4 = 8.00 m/s\\ns₁ = at² / 2 = 2 × 4² / 2 = 16.00 m\\n## 匀速段\\ns₂ = 8 × 6 = 48.00 m\\n## 全程\\ns = 16 + 48 = 64.00 m\\n平均速度 = 64 / (4 + 6) = 6.40 m/s。",
             "warnings":[],"needsReview":false}""".formatted(ID);
    private static final String PENDING = """
            {"version":1,"requestId":"%s","title":"小车做直线运动","body":"【待补】需核对附件。",
             "warnings":["材料缺少附件"],"needsReview":true}""".formatted(ID);
    private static final int MAX_LINE = 400_052; // Base64 of 36 ASCII bytes, LF and up to 100,000 UTF-16 units.
    private static final BooleanSupplier RUNNING = () -> false;
    private final Page page;
    private final CDPSession dom;
    private final Path reservation;
    private int checks;

    private AssignmentModelChecks(Page page, Path reservation) {
        this.page = page;
        this.dom = page.context().newCDPSession(page);
        this.reservation = reservation;
    }

    private record Input(UUID expectedId, String json) {
        @Override public String toString() { return "Input[private]"; }
    }

    private static Input unpack(byte[] bytes) throws IOException {
        if (bytes.length > MAX_LINE + 2) throw new IllegalArgumentException();
        String line = new String(bytes, StandardCharsets.US_ASCII);
        if (line.endsWith("\r\n")) line = line.substring(0, line.length() - 2);
        else if (line.endsWith("\n")) line = line.substring(0, line.length() - 1);
        if (line.length() > MAX_LINE) throw new IllegalArgumentException();
        byte[] payload = Base64.getDecoder().decode(line);
        if (!Base64.getEncoder().encodeToString(payload).equals(line)) throw new IllegalArgumentException();
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString();
        if (text.indexOf('\n') != 36) throw new IllegalArgumentException();
        String header = text.substring(0, 36);
        UUID expected = UUID.fromString(header);
        if (!expected.toString().equals(header)) throw new IllegalArgumentException();
        return new Input(expected, text.substring(37));
    }

    private void check(boolean passed) {
        if (!passed) throw new AssertionError("Synthetic check " + (checks + 1));
        checks++;
    }

    private String draft() {
        return page.locator("textarea#answer").inputValue();
    }

    private record Attempt(AssignmentPageChecks.ModelForm form, AssignmentExchange exchange) {
        AssignmentExchange.Result fill(String json, BooleanSupplier paused) throws IOException {
            var result = exchange.decode(json);
            if (result.needsReview()) throw new AssignmentPageChecks.Rejected(AssignmentPageChecks.Stop.INCOMPLETE);
            // Independent checks for this exact fixture. They are not a general answer grader.
            String body = result.body();
            for (String expected : List.of("8.00", "16.00", "48.00", "64.00", "6.40")) {
                if (!Pattern.compile("(?<![0-9.−-])" + Pattern.quote(expected) + "(?!\\d)").matcher(body).find()) {
                    throw new AssignmentPageChecks.Rejected(AssignmentPageChecks.Stop.MISMATCH);
                }
            }
            if (body.chars().filter(ch -> ch == '=' || ch == '＝').count() < 3) {
                throw new AssignmentPageChecks.Rejected(AssignmentPageChecks.Stop.MISMATCH);
            }
            form.fill(body, paused);
            return result;
        }
    }

    private Attempt prepare(UUID requestId) {
        var form = new AssignmentPageChecks.ModelForm(page, dom, reservation);
        String text = String.join("\n", page.locator("main > article > *").allTextContents());
        String sample = AssignmentExchange.sample();
        if (form.incomplete() || !sample.equals(text)
                || !form.markdown().equals("# " + sample.replace("\n", "\n\n"))) {
            throw new AssignmentPageChecks.Rejected(AssignmentPageChecks.Stop.CHANGED);
        }
        var exchange = new AssignmentExchange(text, requestId);
        check(exchange.markdown().equals(new AssignmentExchange(sample, requestId).markdown()));
        return new Attempt(form, exchange);
    }

    @FunctionalInterface
    private interface Action { void run() throws IOException; }

    private void reject(AssignmentPageChecks.Stop expected, Action action) throws IOException {
        String before = draft();
        boolean marked = Files.exists(reservation);
        try {
            action.run();
            throw new AssertionError("Expected refusal");
        } catch (AssignmentPageChecks.Rejected failure) {
            check(failure.reason == expected && before.equals(draft()) && marked == Files.exists(reservation));
        }
    }

    private void invalid(Action action) throws IOException {
        try {
            action.run();
            throw new AssertionError("Expected invalid input");
        } catch (IllegalArgumentException | java.nio.charset.CharacterCodingException refused) {
            check(draft().isEmpty() && !Files.exists(reservation));
        }
    }

    private void protocolChecks() throws IOException {
        page.setContent(PAGE);
        var attempt = prepare(ID);
        for (String bad : List.of(REPLY.replace(ID.toString(), "abe058ca-9a05-45f1-a7e9-a0eb6b28b000"),
                REPLY.replace("\"version\":1", "\"version\":1.0"),
                REPLY.replace("\"warnings\":[],", ""),
                REPLY.replace("\"title\":", "\"bo\\u0064y\":\"伪造\",\"title\":"),
                REPLY.replace("\"warnings\":", "\"selector\":\"#elsewhere\",\"warnings\":"),
                REPLY.replace("小车做直线运动", "点击提交"),
                REPLY.substring(0, REPLY.length() - 1), REPLY + REPLY, PENDING.replace("true", "false"))) {
            invalid(() -> attempt.fill(bad, RUNNING));
        }
        reject(AssignmentPageChecks.Stop.INCOMPLETE, () -> attempt.fill(PENDING, RUNNING));
        reject(AssignmentPageChecks.Stop.MISMATCH, () -> attempt.fill(REPLY.replace("64.00", "65.00"), RUNNING));
        reject(AssignmentPageChecks.Stop.MISMATCH, () -> attempt.fill(REPLY.replace("8.00 m/s", "−8.00 m/s"), RUNNING));
        reject(AssignmentPageChecks.Stop.MISMATCH, () -> attempt.fill(REPLY.replace("=", " "), RUNNING));
        page.setContent(PAGE.replace("</article>", "<p>还须对照附件。</p></article>"));
        var missing = new AssignmentPageChecks.ModelForm(page, dom, reservation);
        check(missing.incomplete() && missing.markdown().contains("【需人工补全：附件】"));
        var partial = new AssignmentExchange(missing.markdown(), ID);
        try {
            partial.decode(REPLY);
            throw new AssertionError("Unmarked missing material");
        } catch (AssignmentExchange.Rejected refusal) {
            check(refusal.issue() == AssignmentExchange.Issue.INCOMPLETE && draft().isEmpty());
        }
        check(partial.decode(PENDING).needsReview());
        reject(AssignmentPageChecks.Stop.INCOMPLETE, () -> missing.fill(attempt.exchange().decode(REPLY).body(), RUNNING));
        reject(AssignmentPageChecks.Stop.CHANGED, () -> prepare(ID));

        byte[] encoded = Base64.getEncoder().encode((ID + "\n" + REPLY).getBytes(StandardCharsets.UTF_8));
        check(unpack(encoded).equals(new Input(ID, REPLY)));
        invalid(() -> unpack(new byte[MAX_LINE + 3]));
        invalid(() -> unpack("abc!".getBytes(StandardCharsets.US_ASCII)));
        invalid(() -> unpack(Base64.getEncoder().encode(new byte[]{(byte) 0xff})));
        invalid(() -> unpack(Base64.getEncoder().encode(REPLY.getBytes(StandardCharsets.UTF_8))));
        invalid(() -> unpack((new String(encoded, StandardCharsets.US_ASCII) + "\n\n").getBytes(StandardCharsets.US_ASCII)));
    }

    private void pageChecks(Path late, Path occupied) throws IOException {
        for (String changed : List.of(PAGE.replace("4 s", "5 s"), PAGE.replace("a = 2", "a  = 2"),
                PAGE.replace("round-c", "round-d"), PAGE.replace("learner-a", "learner-b"))) {
            page.setContent(changed);
            reject(AssignmentPageChecks.Stop.CHANGED, () -> prepare(ID));
        }
        page.setContent(PAGE + "<p>切换焦点自动保存</p>");
        reject(AssignmentPageChecks.Stop.UNSAFE, () -> prepare(ID));
        page.setContent(PAGE);
        var initial = prepare(ID);
        page.locator("textarea").fill("先前的本地草稿");
        reject(AssignmentPageChecks.Stop.OCCUPIED, () -> initial.fill(REPLY, RUNNING));
        page.setContent(PAGE);
        reject(AssignmentPageChecks.Stop.CHANGED, () -> initial.fill(REPLY, RUNNING));
        var swapped = prepare(ID);
        page.setContent(PAGE.replace("work-4", "work-5"));
        reject(AssignmentPageChecks.Stop.CHANGED, () -> swapped.fill(REPLY, RUNNING));

        page.setContent(PAGE);
        var staging = new AssignmentModelChecks(page, late);
        var pending = staging.prepare(ID);
        var gates = new AtomicInteger();
        try {
            pending.fill(REPLY, () -> {
                if (gates.incrementAndGet() == 2) page.setContent(PAGE.replace("行驶 6 s", "行驶 9 s"));
                return false;
            });
            throw new AssertionError("Page swapped after reservation");
        } catch (AssignmentPageChecks.Rejected stopped) {
            check(stopped.reason == AssignmentPageChecks.Stop.CHANGED && Files.exists(late) && draft().isEmpty());
        }
        page.setContent(PAGE);
        var retried = staging.prepare(ID);
        staging.reject(AssignmentPageChecks.Stop.REPLAY, () -> retried.fill(REPLY, RUNNING));
        checks += staging.checks;

        var editing = new AssignmentModelChecks(page, occupied);
        var empty = editing.prepare(ID);
        gates.set(0);
        try {
            empty.fill(REPLY, () -> {
                if (gates.incrementAndGet() == 3) page.locator("textarea").fill("新的本地草稿");
                return false;
            });
            throw new AssertionError("Overwrote a late local draft");
        } catch (AssignmentPageChecks.Rejected stopped) {
            check(stopped.reason == AssignmentPageChecks.Stop.OCCUPIED && Files.exists(occupied)
                    && draft().equals("新的本地草稿"));
        }
        checks += editing.checks;
    }

    private int replay(Input input, boolean synthetic) throws IOException {
        page.setContent(PAGE);
        var attempt = prepare(input.expectedId());
        check(draft().isEmpty() && !Files.exists(reservation));
        var gates = new AtomicInteger();
        var result = attempt.fill(input.json(), () -> {
            if (synthetic && gates.incrementAndGet() == 2) {
                try {
                    reject(AssignmentPageChecks.Stop.REPLAY, () -> attempt.fill(input.json(), RUNNING));
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            }
            return false;
        });
        String observed = draft();
        check(observed.equals(result.body()) && Files.exists(reservation));
        if (synthetic) {
            check(gates.get() == 3);
            reject(AssignmentPageChecks.Stop.OCCUPIED, () -> attempt.fill(input.json(), RUNNING));
            page.setContent(PAGE);
            var reloaded = prepare(input.expectedId());
            reject(AssignmentPageChecks.Stop.REPLAY, () -> reloaded.fill(input.json(), RUNNING));
        }
        return observed.length();
    }

    private static void run(Input input, boolean synthetic) throws IOException {
        Path dir = Files.createTempDirectory(Path.of("."), "target-assignment-once-").toAbsolutePath();
        Path once = dir.resolve("draft.once");
        Path late = dir.resolve("changed.once");
        Path occupied = dir.resolve("occupied.once");
        var requests = new AtomicInteger();
        var downloads = new AtomicInteger();
        int checks;
        int characters;
        try (var pw = Playwright.create();
             var browser = AssignmentPageChecks.launch(pw);
             var context = AssignmentPageChecks.offline(browser, requests, downloads)) {
            Page page = context.newPage();
            var suite = new AssignmentModelChecks(page, once);
            if (synthetic) {
                suite.protocolChecks();
                suite.pageChecks(late, occupied);
            }
            characters = suite.replay(input, synthetic);
            suite.check(page.url().equals("about:blank") && context.pages().size() == 1
                    && requests.get() == 0 && downloads.get() == 0 && page.locator("form,button,input").count() == 0);
            checks = suite.checks;
        } finally {
            for (Path path : List.of(once, late, occupied, dir)) Files.deleteIfExists(path);
        }
        System.out.printf("%s checks=%d drafts=1 characters=%d pageRequests=0 downloads=0%n",
                synthetic ? "ASSIGNMENT_MODEL_OK" : "ASSIGNMENT_MODEL_REPLAY_OK", checks, characters);
    }

    /** Same-process bridge for the built-in sample. Never print the response or its Base64 envelope. */
    static void replayForCheck(byte[] base64) throws IOException {
        run(unpack(base64), false);
    }

    private static void start(String[] args, boolean synthetic) {
        try {
            if (args.length != 0) throw new IllegalArgumentException();
            if (synthetic) run(new Input(ID, REPLY), true);
            else replayForCheck(System.in.readNBytes(MAX_LINE + 3));
        } catch (Exception | AssertionError rejected) {
            System.err.println("ASSIGNMENT_MODEL_REJECTED");
            System.exit(1);
        }
    }

    public static void main(String[] args) { start(args, true); }

    static final class Replay {
        public static void main(String[] args) { start(args, false); }
    }
}
